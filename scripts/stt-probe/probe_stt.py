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
  fingerprint  offline fingerprint from a CSV (--from-csv) or live drift diff
             against the committed baseline (--diff, paid, per-run cap 0.20)
  defaults   offline shipped STT defaults derived from the committed
             fingerprint (requires --date YYYY-MM-DD; no network, no
             credentials)
  --self-test  offline checks (redaction, budget brake, classification, CSV,
             fingerprint, diff, defaults and exit codes)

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
import contextlib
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

# #347: committed speech audio probe, fingerprint baseline and drift-diff axis sets.
PROBE_DIR = Path(__file__).resolve().parent / "audio"
PROBE_WAV = PROBE_DIR / "probe.wav"
PROBE_OGG = PROBE_DIR / "probe.ogg"
DEFAULT_FINGERPRINT = Path(__file__).resolve().parent / "fingerprint.tsv"
# #352: the harness probe model used by the error_unknown_model cell; skipped
# by name when deriving the shipped STT defaults.
PROBE_MODEL = "probe-no-such-model-332"
DEFAULT_DEFAULTS = (
    Path(__file__).resolve().parent.parent.parent
    / "core" / "src" / "main" / "resources"
    / "com" / "georgernstgraf" / "polishedrecognition" / "stt-defaults.json"
)
DEFAULTS_FORMAT_VERSION = 1
DEFAULTS_AXES = ("baseline_verbose", "response_format_json", "param_prompt")
APP_RELEVANT_AXES = {
    "baseline_verbose", "response_format_json", "param_prompt",
    "format_ogg", "limit_duration_bound", "limit_bytes_bound",
}
SKIP_FINGERPRINT_AXES = {
    "catalog", "limit_duration", "limit_bytes",
    "limit_duration_summary", "limit_bytes_summary",
}
FINGERPRINT_COLUMNS = [
    "provider", "model", "axis", "appRelevant",
    "httpStatus", "classification", "errorClass", "responseFields",
]
PROVIDER_LEVEL_AXES = {"endpoint_existence", "error_unknown_model"}
FINGERPRINT_CAP_USD = 0.20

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

def probe_endpoint_existence(provider, token, kind, timeout):
    """Free endpoint-existence probe: mandatory control GET, invalid POST.

    Reused by ``endpoints`` and the #347 fingerprint diff. Returns the
    record-field dict (no ledger write, no print).
    """
    oauth = kind == "oauth"
    base = PROVIDER_BASE.get(provider)
    # 1) mandatory positive control: GET {base}/models
    #    OAuth entries are single-shot (endpoint_call): no retry loop may
    #    re-send the access value.
    control = endpoint_call(
        oauth, "GET", models_url(provider), token,
        timeout=timeout if timeout < CONTROL_TIMEOUT else CONTROL_TIMEOUT)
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
    return {
        "base": base,
        "controlStatus": control_status,
        "controlErrorText": control_text,
        "httpStatus": probe_status,
        "elapsedMs": probe_elapsed,
        "classification": label,
        "errorClass": (error_class(probe_status, probe_error)
                       if probe_status is not None or probe_error else None),
        "errorText": probe_text,
        "note": note,
        "credentialKind": kind,
    }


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
        probed = probe_endpoint_existence(provider, token, kind, args.timeout)
        record = base_record(
            "endpoints", provider, axis="endpoint_existence", encoding="none",
            http_status=probed["httpStatus"], elapsed_ms=probed["elapsedMs"],
            classification=probed["classification"],
            error_class_=probed["errorClass"],
            error_text=probed["errorText"],
            cost=0.0, cost_source="free",
            note=probed["note"],
            controlStatus=probed["controlStatus"],
            controlErrorText=probed["controlErrorText"],
            credentialKind=probed["credentialKind"],
            baseUrl=probed["base"],
        )
        ledger.append("endpoints.jsonl", record)
        print(f"endpoints {provider:18s} control={probed['controlStatus']} "
              f"probe={probed['httpStatus']} -> {probed['classification']}")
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


def matrix_cell_record(run, provider, model, axis, kind, kwargs, fixture,
                       result, encoding, pricing, estimate):
    """Build the JSONL record for one matrix cell response (shared helper)."""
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
    return base_record(
        run, provider, model, axis=axis,
        encoding=encoding,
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
                record = matrix_cell_record(
                    "matrix", provider, model, axis, kind, kwargs, fixture,
                    result, encoding, pricing, estimate)
                ledger.append("matrix.jsonl", record)
                rows += 1
                if args.verbose:
                    print(f"  {provider}/{model}/{axis}: {status} cost={record['costUsd']:.6f}")
        # per-endpoint error case: unknown model
        if not budget_stopped:
            fixture = fixtures["wav"]
            estimate = pricing.estimate(provider, PROBE_MODEL,
                                        fixture["duration_s"] or 3.0)
            if ledger.can_spend(estimate):
                result, encoding = send_cell(
                    provider, PROBE_MODEL, "error_unknown_model",
                    "multipart", {"fields": [("response_format", "verbose_json")],
                                  "params": {"response_format": "verbose_json"}},
                    fixture, token, args.timeout)
                sent += 1
                status = result["status"]
                ledger.append("matrix.jsonl", base_record(
                    "matrix", provider, PROBE_MODEL,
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
                 send_fn, timeout, rf, quiet=False):
    """One explicit request at exactly the confirmed upper bound.

    Returns the written record (or the budget record when blocked).
    """
    data, desc, duration_s = send_fn(value)
    estimate = pricing.estimate(provider, model, duration_s)
    if not ledger.can_spend(estimate):
        record = base_record(
            "limits", provider, model, axis=axis + "_bound", encoding="multipart",
            format=("ogg" if "duration" in axis else "wav"), bytes_=len(data),
            duration_s=round(duration_s, 2), params={"response_format": rf},
            classification=NOT_MEASURED_BUDGET, cost=0.0, cost_source="none",
            note="budget cap reached before request")
        ledger.append("limits.jsonl", record)
        return record
    result = _limit_request(provider, model, token, label, desc["ctype"], data, timeout, rf)
    status = result["status"]
    usage = usage_cost_from_body(result["body"]) if status == 200 else None
    ok = status == 200
    cost = (usage if usage is not None else estimate) if ok else 0.0
    source = ("usage.cost" if usage is not None else "estimate") if ok else "none"
    if ok:
        pricing.calibrate(provider, model, usage, duration_s)
    record = base_record(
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
        note=f"upper bound probe at {value}")
    ledger.append("limits.jsonl", record)
    if not quiet:
        print(f"limits {provider}/{model}/{axis}_bound: -> {status}")
    return record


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
# subcommand: fingerprint (#347)
# --------------------------------------------------------------------------

def comma_list(value):
    return [part.strip() for part in (value or "").split(",") if part.strip()]


def is_app_relevant(axis: str) -> bool:
    return axis in APP_RELEVANT_AXES


def response_field_names(value):
    """Sorted response field names from a responseFields cell/record."""
    if value is None or value == "":
        return ""
    parsed = value
    if isinstance(value, str):
        try:
            parsed = json.loads(value)
        except Exception:
            return ""
    if not isinstance(parsed, dict):
        return ""
    keys = parsed.get("_keys")
    if not isinstance(keys, list):
        return ""
    return ",".join(sorted(str(name) for name in keys))


def measurement_tuple(record):
    """Canonical fingerprint tuple: status, class, error class, fields."""
    status = record.get("httpStatus")
    status_text = "" if status is None or status == "" else str(status)
    classification = record.get("classification") or ""
    error_cls = record.get("errorClass") or ""
    return (status_text, str(classification), str(error_cls),
            response_field_names(record.get("responseFields")))


def fingerprint_rows(records):
    """Collapse measurement rows to one deterministic tuple per key."""
    rows = {}
    for record in records:
        axis = record.get("axis") or ""
        if axis in SKIP_FINGERPRINT_AXES:
            continue
        key = (record.get("provider") or "", record.get("model") or "", axis)
        tup = measurement_tuple(record)
        current = rows.get(key)
        if current is None or tup > current:
            rows[key] = tup
    return rows


def fingerprint_from_csv(path):
    with Path(path).open("r", encoding="utf-8", newline="") as handle:
        return fingerprint_rows(list(csv.DictReader(handle)))


def render_fingerprint(rows):
    lines = ["\t".join(FINGERPRINT_COLUMNS)]
    for key in sorted(rows):
        provider, model, axis = key
        status, classification, error_cls, fields = rows[key]
        lines.append("\t".join([
            provider, model, axis,
            "true" if is_app_relevant(axis) else "false",
            status, classification, error_cls, fields,
        ]))
    return "\n".join(lines) + "\n"


def parse_fingerprint(text):
    rows = {}
    lines = text.splitlines()
    if not lines:
        raise ValueError("empty fingerprint file")
    if lines[0].split("\t") != FINGERPRINT_COLUMNS:
        raise ValueError("unexpected fingerprint header")
    for line in lines[1:]:
        if not line:
            continue
        parts = line.split("\t")
        if len(parts) != len(FINGERPRINT_COLUMNS):
            raise ValueError(f"malformed fingerprint line: {line[:80]}")
        provider, model, axis, _app, status, classification, error_cls, fields = parts
        rows[(provider, model, axis)] = (status, classification, error_cls, fields)
    return rows


def normalize_base_url(url):
    """Python counterpart of SettingsStore.normalizeBaseUrl (#215, #352)."""
    trimmed = url.strip().rstrip("/")
    scheme_end = trimmed.find("://")
    if scheme_end > 0:
        rest = trimmed[scheme_end + 3:]
        path_start = rest.find("/")
        authority = (rest[:path_start] if path_start >= 0 else rest).lower()
        path = rest[path_start:] if path_start >= 0 else ""
        trimmed = trimmed[:scheme_end].lower() + "://" + authority + path
    if not trimmed:
        return ""
    return trimmed + "/"


def _cell_is_ok(cell):
    return cell is not None and cell[0] == "200" and cell[1] == OK


def _cell_is_refusal(cell):
    return cell is not None and cell[0] == "400" and cell[1] != OK


def defaults_entries(rows, date):
    """Derive the shipped STT defaults from a parsed fingerprint (#352)."""
    cells_by_model = {}
    for provider, model, axis in rows:
        if model == "" or axis not in DEFAULTS_AXES:
            continue
        if model.endswith(":batch") or model == PROBE_MODEL:
            continue
        cells_by_model.setdefault((provider, model), {})[axis] = rows[
            (provider, model, axis)]
    entries = {}
    for (provider, model), cells in sorted(cells_by_model.items()):
        if provider not in PROVIDER_BASE:
            raise ValueError(f"unknown provider {provider!r} in fingerprint")
        base = normalize_base_url(PROVIDER_BASE[provider])
        entry = {}
        verbose = cells.get("baseline_verbose")
        json_cell = cells.get("response_format_json")
        prompt_cell = cells.get("param_prompt")
        if _cell_is_ok(verbose):
            entry["responseFormat"] = "verbose_json"
        elif _cell_is_refusal(verbose) and _cell_is_ok(json_cell):
            entry["responseFormat"] = "json"
        if _cell_is_ok(prompt_cell):
            entry["prompt"] = True
        elif _cell_is_refusal(prompt_cell):
            entry["prompt"] = False
        if not entry:
            continue
        entry["fingerprintDate"] = date
        entries.setdefault(base, {})[model] = entry
    return entries


def render_defaults(entries):
    payload = {"formatVersion": DEFAULTS_FORMAT_VERSION, "entries": entries}
    return json.dumps(payload, indent=2, sort_keys=True, ensure_ascii=True) + "\n"


def cmd_defaults(args):
    def fail(message):
        print(f"defaults: {redact(str(message))}", file=sys.stderr)
        return 2

    try:
        date = getattr(args, "date", None)
        if not date or not re.fullmatch(r"\d{4}-\d{2}-\d{2}", str(date)):
            return fail(f"invalid --date {date!r} (expected YYYY-MM-DD)")
        try:
            datetime.strptime(str(date), "%Y-%m-%d")
        except ValueError:
            return fail(f"invalid --date {date!r} (expected YYYY-MM-DD)")
        baseline_path = Path(getattr(args, "baseline", None) or DEFAULT_FINGERPRINT)
        if not baseline_path.exists():
            return fail(f"missing baseline file {baseline_path}")
        baseline = parse_fingerprint(baseline_path.read_text(encoding="utf-8"))
        entries = defaults_entries(baseline, str(date))
        text = render_defaults(entries)
        out = getattr(args, "out", None)
        if out:
            out_path = Path(out)
            out_path.parent.mkdir(parents=True, exist_ok=True)
            out_path.write_text(text, encoding="utf-8")
        else:
            sys.stdout.write(text)
        return 0
    except SystemExit as exc:
        code = exc.code
        message = "defaults aborted" if code in (None, 0) else str(code)
        return fail(message)
    except Exception as exc:
        return fail(f"{type(exc).__name__}: {exc}")


def fingerprint_scope(baseline, endpoints=None, models=None, axes=None):
    keys = list(baseline)
    if endpoints:
        keys = [k for k in keys if k[0] in endpoints]
    if models:
        providers_for_model = {
            k[0] for k in keys
            if k[2] not in PROVIDER_LEVEL_AXES and k[1] in models
        }
        keys = [
            k for k in keys
            if (k[2] not in PROVIDER_LEVEL_AXES and k[1] in models)
            or (k[2] in PROVIDER_LEVEL_AXES and k[0] in providers_for_model)
        ]
    if axes:
        keys = [k for k in keys if k[2] in axes]
    return sorted(set(keys))


def derived_response_format(baseline, provider, model):
    """Deterministic response_format for format_ogg/error_bad_format cells."""
    if provider == "openrouter":
        json_cell = baseline.get((provider, model, "response_format_json"))
        verbose_cell = baseline.get((provider, model, "baseline_verbose"))
        if (json_cell is not None and json_cell[1] == OK
                and (verbose_cell is None or verbose_cell[1] != OK)):
            return "json"
    return "verbose_json"


def is_unmeasured_cell(tup):
    return str(tup[1]).startswith("not measured")


def is_network_error_cell(tup):
    status, classification, error_cls, _fields = tup
    return (classification in ("network error", "not checked (network)")
            or error_cls in ("network", "timeout")
            or status in ("", "None", "null"))


def is_credential_failure_cell(tup):
    status, classification, error_cls, _fields = tup
    if classification == NOT_MEASURED_NO_KEY:
        return True
    if status in ("401", "403"):
        return True
    if classification in ("unclear (auth/base)", "not checked (http 401)"):
        return True
    if classification.startswith("not checked (http 401)"):
        return True
    if error_cls == "auth":
        return True
    return False


def diff_fingerprints(baseline, fresh, remeasure, working_providers=None):
    """Compare, confirm each differing cell once; returns exit 0/1/2 tuple."""
    if working_providers is None:
        working_providers = {
            key[0] for key, tup in baseline.items()
            if tup[1] in (OK, EXISTS) or tup[0] == "200"
        }
    keys = sorted(baseline)
    for key in keys:
        if key not in fresh:
            return 2, [], [], f"no fresh measurement for {'/'.join(key)}"
    for key in keys:
        tup = fresh[key]
        if key[0] in working_providers and is_credential_failure_cell(tup):
            return 2, [], [], f"credential failure on previously working endpoint {key[0]}"
    for key in keys:
        tup = fresh[key]
        if is_unmeasured_cell(tup):
            return 2, [], [], f"not measured cell {'/'.join(key)}: {tup[1]}"
        if is_network_error_cell(tup):
            return 2, [], [], f"network error for cell {'/'.join(key)}: {tup[1]}"
    changed = []
    transient = []
    for key in keys:
        old = baseline[key]
        new = fresh[key]
        if old == new:
            continue
        again = remeasure(key)
        if key[0] in working_providers and is_credential_failure_cell(again):
            return 2, [], [], f"credential failure on previously working endpoint {key[0]}"
        if is_unmeasured_cell(again):
            return 2, [], [], f"not measured cell {'/'.join(key)}: {again[1]}"
        if is_network_error_cell(again):
            return 2, [], [], f"network error for cell {'/'.join(key)}: {again[1]}"
        if again == new:
            changed.append((key, old, new))
        elif again == old:
            transient.append((key, old, new))
        else:
            return 2, [], [], f"unstable re-measurement for {'/'.join(key)}"
    if changed:
        return 1, changed, transient, None
    return 0, [], transient, None


def render_issue_body(changed):
    app_lines = []
    observation_lines = []
    for key, old, new in sorted(changed, key=lambda item: item[0]):
        provider, model, axis = key
        line = (f"- `{provider}` / `{model}` / `{axis}`: "
                f"httpStatus `{old[0]}` -> `{new[0]}`; "
                f"classification `{old[1]}` -> `{new[1]}`; "
                f"errorClass `{old[2]}` -> `{new[2]}`; "
                f"responseFields `{old[3]}` -> `{new[3]}`")
        if is_app_relevant(axis):
            app_lines.append(line)
        else:
            observation_lines.append(line)
    lines = ["## Confirmed STT provider changes", ""]
    if app_lines:
        lines.extend(["### App-relevant"] + app_lines + [""])
    if observation_lines:
        lines.extend(["### Observation"] + observation_lines + [""])
    return "\n".join(lines).rstrip("\n") + "\n"


def fingerprint_from_csv_command(args):
    rows = fingerprint_from_csv(Path(args.from_csv))
    text = render_fingerprint(rows)
    if args.out:
        out_path = Path(args.out)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        out_path.write_text(text, encoding="utf-8")
    else:
        sys.stdout.write(text)
    return 0


class LiveMeasure:
    """Fresh measurement of one baseline cell for ``fingerprint --diff``."""

    def __init__(self, args, baseline):
        self.args = args
        self.baseline = baseline
        self.out = Path(args.out)
        self.out.mkdir(parents=True, exist_ok=True)
        self.auth = load_auth()
        self.ledger = Ledger(self.out, args.budget_usd)
        self.pricing = Pricing(self.out)
        if not PROBE_WAV.exists() or not PROBE_OGG.exists():
            missing = [str(p) for p in (PROBE_WAV, PROBE_OGG) if not p.exists()]
            raise SystemExit(f"{PROG}: missing audio probe: {', '.join(missing)}")
        bad_path = audio_dir(self.out) / "bad.wav"
        bad_path.parent.mkdir(parents=True, exist_ok=True)
        if not bad_path.exists():
            bad_path.write_bytes(b"not a valid audio file (#347 probe)\n")
        paths = {"wav": PROBE_WAV, "ogg": PROBE_OGG, "bad": bad_path}
        self.fixtures = {key: fixture_info(paths, key)
                         for key in ("wav", "ogg", "bad")}
        self.pcm16 = _pcm_frames(PROBE_WAV)
        self.work = audio_dir(self.out) / "limits"
        self.cells = {cell[0]: cell for cell in matrix_cells()}
        self.tokens = {}
        self.slice_fixture = None

    def _probe_slice(self, seconds=3.0):
        """A 3 s slice of the committed WAV probe for ``error_unknown_model``."""
        if self.slice_fixture is None:
            data = wav_bytes_for_duration(seconds, self.pcm16)
            path = audio_dir(self.out) / f"probe_slice_{seconds:.0f}s.wav"
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
            self.slice_fixture = {
                "path": path, "data": data, "bytes": len(data),
                "duration_s": seconds,
                "filename": "audio.wav", "content_type": "audio/wav",
            }
        return self.slice_fixture

    def _token(self, provider):
        if provider not in self.tokens:
            self.tokens[provider] = credential_for(self.auth, provider)
        return self.tokens[provider]

    def _record_not_measured(self, provider, model, axis, classification, note):
        record = base_record(
            "fingerprint", provider, model, axis=axis, encoding="none",
            classification=classification, error_class_="config",
            cost=0.0, cost_source="none", note=note)
        self.ledger.append("fingerprint.jsonl", record)
        return measurement_tuple(record)

    def _verbose(self, provider, model, axis, record):
        if self.args.verbose:
            print(f"  fingerprint {provider}/{model}/{axis}: "
                  f"{record.get('httpStatus')} cost={record.get('costUsd', 0.0):.6f}",
                  file=sys.stderr)

    def _send_duration(self, seconds):
        self.work.mkdir(parents=True, exist_ok=True)
        wav_path = self.work / f"dur_{seconds:.1f}s.wav"
        ogg_path = self.work / f"dur_{seconds:.1f}s.ogg"
        if not ogg_path.exists():
            wav_path.write_bytes(wav_bytes_for_duration(seconds, self.pcm16))
            encode_ogg(wav_path, ogg_path)
        data = ogg_path.read_bytes()
        return data, {"ctype": "audio/ogg", "name": "audio.ogg"}, seconds

    def _send_bytes(self, nbytes):
        data = wav_bytes_of(int(nbytes), self.pcm16)
        return data, {"ctype": "audio/wav", "name": "audio.wav"}, len(data) / 96000.0

    def __call__(self, key):
        provider, model, axis = key
        token, kind = self._token(provider)
        if not token:
            return self._record_not_measured(
                provider, model, axis, NOT_MEASURED_NO_KEY,
                "no credential in auth file")
        if axis == "endpoint_existence":
            probed = probe_endpoint_existence(provider, token, kind, self.args.timeout)
            record = base_record(
                "fingerprint", provider, axis="endpoint_existence", encoding="none",
                http_status=probed["httpStatus"], elapsed_ms=probed["elapsedMs"],
                classification=probed["classification"],
                error_class_=probed["errorClass"], error_text=probed["errorText"],
                cost=0.0, cost_source="free", note=probed["note"],
                controlStatus=probed["controlStatus"],
                controlErrorText=probed["controlErrorText"],
                credentialKind=probed["credentialKind"], baseUrl=probed["base"])
            self.ledger.append("fingerprint.jsonl", record)
            self._verbose(provider, model, axis, record)
            return measurement_tuple(record)
        if axis == "error_unknown_model":
            # A 3 s slice of the probe matches the baseline's 3 s fixture so
            # the cost estimate and the request agree (the default 0.20 cap
            # and the $0.05 smoke cap stay meaningful for this cell).
            fixture = self._probe_slice(3.0)
            estimate = self.pricing.estimate(
                provider, PROBE_MODEL,
                fixture["duration_s"] or 3.0)
            if not self.ledger.can_spend(estimate):
                return self._record_not_measured(
                    provider, model, axis, NOT_MEASURED_BUDGET,
                    "budget cap reached before request")
            result, encoding = send_cell(
                provider, PROBE_MODEL, "error_unknown_model",
                "multipart",
                {"fields": [("response_format", "verbose_json")],
                 "params": {"response_format": "verbose_json"}},
                fixture, token, self.args.timeout)
            status = result["status"]
            usage_cost = usage_cost_from_body(result["body"]) if status == 200 else None
            if status == 200:
                cost = usage_cost if usage_cost is not None else estimate
                source = "usage.cost" if usage_cost is not None else "estimate"
            else:
                cost = 0.0
                source = "none"
            record = base_record(
                "fingerprint", provider, PROBE_MODEL,
                axis="error_unknown_model", encoding=encoding, format="wav",
                bytes_=fixture["bytes"], duration_s=fixture["duration_s"],
                params={"response_format": "verbose_json"},
                http_status=status, elapsed_ms=result["elapsedMs"],
                classification=OK if status == 200 else (
                    f"http {status}" if status else "network error"),
                error_class_=error_class(status, result["error"]),
                error_text=(redact(result["error"]) if result["error"]
                            else (extract_error_text(result["body"])
                                  if status != 200 else None)),
                usage_cost=usage_cost, cost=cost, cost_source=source)
            self.ledger.append("fingerprint.jsonl", record)
            self._verbose(provider, model, axis, record)
            return measurement_tuple(record)
        if axis in ("limit_duration_bound", "limit_bytes_bound"):
            base_axis = axis[:-len("_bound")]
            rf = derived_response_format(self.baseline, provider, model)
            if axis == "limit_duration_bound":
                record = _bound_probe(
                    "audio.ogg", provider, model, token, base_axis,
                    self.ledger, self.pricing, UPPER_BOUND_SECONDS,
                    self._send_duration, self.args.timeout, rf, quiet=True)
            else:
                record = _bound_probe(
                    "audio.wav", provider, model, token, base_axis,
                    self.ledger, self.pricing, UPPER_BOUND_BYTES,
                    self._send_bytes, self.args.timeout, rf, quiet=True)
            self._verbose(provider, model, axis, record)
            return measurement_tuple(record)
        cell = self.cells.get(axis)
        if cell is None:
            raise SystemExit(f"{PROG}: unknown matrix axis {axis}")
        _axis, kind, kwargs = cell
        if provider == "openrouter" and axis in ("format_ogg", "error_bad_format"):
            rf = derived_response_format(self.baseline, provider, model)
            kwargs = {"fields": [("response_format", rf)],
                      "fixture": kwargs["fixture"],
                      "params": {"response_format": rf}}
        fixture = self.fixtures[kwargs["fixture"]]
        estimate = self.pricing.estimate(provider, model, fixture["duration_s"] or 3.0)
        if not self.ledger.can_spend(estimate):
            return self._record_not_measured(
                provider, model, axis, NOT_MEASURED_BUDGET,
                "budget cap reached before request")
        result, encoding = send_cell(provider, model, axis, kind, kwargs,
                                     fixture, token, self.args.timeout)
        record = matrix_cell_record(
            "fingerprint", provider, model, axis, kind, kwargs, fixture,
            result, encoding, self.pricing, estimate)
        self.ledger.append("fingerprint.jsonl", record)
        self._verbose(provider, model, axis, record)
        return measurement_tuple(record)


def cmd_fingerprint(args, _measure=None):
    def fail(message):
        print(f"fingerprint: {redact(str(message))}", file=sys.stderr)
        return 2

    try:
        from_csv = getattr(args, "from_csv", None)
        diff = bool(getattr(args, "diff", False))
        out = getattr(args, "out", None)
        if from_csv and diff:
            return fail("--from-csv and --diff are exclusive")
        if not from_csv and not diff:
            return fail("fingerprint needs --from-csv or --diff")
        if diff and not out:
            return fail("--diff requires --out <dir>")
        if from_csv:
            return fingerprint_from_csv_command(args)
        baseline_path = Path(getattr(args, "baseline", None) or DEFAULT_FINGERPRINT)
        if not baseline_path.exists():
            return fail(f"missing baseline file {baseline_path}")
        baseline = parse_fingerprint(baseline_path.read_text(encoding="utf-8"))
        scope = fingerprint_scope(
            baseline,
            comma_list(getattr(args, "endpoint", "")),
            comma_list(getattr(args, "model", "")),
            comma_list(getattr(args, "axis", "")),
        )
        if not scope:
            return fail("empty scope: no baseline cell matches the filter")
        baseline_scoped = {key: baseline[key] for key in scope}
        measure = _measure if _measure is not None else LiveMeasure(args, baseline)
        fresh = {}
        for key in scope:
            fresh[key] = measure(key)
        working = {
            key[0] for key, tup in baseline.items()
            if tup[1] in (OK, EXISTS) or tup[0] == "200"
        }
        code, changed, transient, infra = diff_fingerprints(
            baseline_scoped, fresh, measure, working_providers=working)
        if code == 2:
            return fail(infra or "infrastructure error")
        if code == 1:
            sys.stdout.write(render_issue_body(changed))
            return 1
        print(f"fingerprint: no change ({len(scope)} cells compared, "
              f"{len(transient)} transient)")
        return 0
    except SystemExit as exc:
        code = exc.code
        message = "fingerprint aborted" if code in (None, 0) else str(code)
        return fail(message)
    except Exception as exc:
        return fail(f"{type(exc).__name__}: {exc}")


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

    # 7) #347 fingerprint canonicalisation, baseline reproduction and drift diff
    check("fingerprint-app-relevant-set", APP_RELEVANT_AXES == {
        "baseline_verbose", "response_format_json", "param_prompt",
        "format_ogg", "limit_duration_bound", "limit_bytes_bound",
    })
    check("fingerprint-app-relevant-non-axis",
          not is_app_relevant("encoding_json") and not is_app_relevant("error_bad_format"))
    check("fingerprint-skip-axes", SKIP_FINGERPRINT_AXES == {
        "catalog", "limit_duration", "limit_bytes",
        "limit_duration_summary", "limit_bytes_summary",
    })
    check("fingerprint-fields-json-text",
          response_field_names('{"_keys":["b","a"]}') == "a,b"
          and response_field_names(None) == "")

    synth = [
        {"provider": "z", "model": "m2", "axis": "baseline_verbose",
         "httpStatus": 200, "classification": OK, "errorClass": "none",
         "responseFields": {"_keys": ["usage", "text"], "text": True},
         "timestamp": "t1", "elapsedMs": 10, "costUsd": 0.5},
        {"provider": "a", "model": "m1", "axis": "param_prompt",
         "httpStatus": "400", "classification": "http 400",
         "errorClass": "bad_request", "responseFields": None,
         "timestamp": "t2", "elapsedMs": 99, "costUsd": 0.0},
        {"provider": "a", "model": "m1", "axis": "encoding_json",
         "httpStatus": 200, "classification": OK, "errorClass": "none",
         "responseFields": {"_keys": ["b", "a"]},
         "timestamp": "t3", "elapsedMs": 1, "costUsd": 0.1},
        {"provider": "a", "model": "m1", "axis": "catalog",
         "httpStatus": 200, "classification": OK, "errorClass": "none",
         "responseFields": None},
        {"provider": "a", "model": "m1", "axis": "limit_duration",
         "httpStatus": 200, "classification": OK, "errorClass": "none",
         "responseFields": None},
    ]
    synth_rows = fingerprint_rows(synth)
    check("fingerprint-synthetic-keys",
          sorted(synth_rows) == [
              ("a", "m1", "encoding_json"),
              ("a", "m1", "param_prompt"),
              ("z", "m2", "baseline_verbose"),
          ], str(sorted(synth_rows)))
    check("fingerprint-fields-sorted",
          synth_rows[("z", "m2", "baseline_verbose")][3] == "text,usage"
          and synth_rows[("a", "m1", "encoding_json")][3] == "a,b")
    synth_text = render_fingerprint(synth_rows)
    synth_lines = synth_text.splitlines()
    check("fingerprint-header", synth_lines[0] == "\t".join(FINGERPRINT_COLUMNS))
    check("fingerprint-app-column",
          synth_lines[1].split("\t")[3] == "false"
          and synth_lines[2].split("\t")[3] == "true"
          and synth_lines[3].split("\t")[3] == "true")
    check("fingerprint-round-trip", parse_fingerprint(synth_text) == synth_rows)
    check("fingerprint-render-deterministic",
          render_fingerprint(fingerprint_rows(list(reversed(synth)))) == synth_text)

    dup_identical = [
        {"provider": "p", "model": "m", "axis": "baseline_verbose",
         "httpStatus": 200, "classification": OK, "errorClass": "none",
         "responseFields": {"_keys": ["text"]},
         "timestamp": "t1", "elapsedMs": 10, "costUsd": 0.1},
        {"provider": "p", "model": "m", "axis": "baseline_verbose",
         "httpStatus": 200, "classification": OK, "errorClass": "none",
         "responseFields": {"_keys": ["text"]},
         "timestamp": "t2", "elapsedMs": 99, "costUsd": 0.9},
    ]
    dup_rows = fingerprint_rows(dup_identical)
    check("fingerprint-identical-duplicates-collapse",
          len(dup_rows) == 1
          and dup_rows[("p", "m", "baseline_verbose")]
          == ("200", OK, "none", "text"))
    check("fingerprint-metadata-ignored",
          render_fingerprint(fingerprint_rows(dup_identical[:1]))
          == render_fingerprint(fingerprint_rows(dup_identical)))
    conflict_a = {
        "provider": "p", "model": "m", "axis": "baseline_verbose",
        "httpStatus": 400, "classification": "http 400",
        "errorClass": "bad_request", "responseFields": None}
    conflict_b = {
        "provider": "p", "model": "m", "axis": "baseline_verbose",
        "httpStatus": 200, "classification": OK,
        "errorClass": "none", "responseFields": {"_keys": ["text"]}}
    max_tuple = max(measurement_tuple(conflict_a), measurement_tuple(conflict_b))
    check("fingerprint-conflicting-duplicates-max",
          fingerprint_rows([conflict_a, conflict_b])[("p", "m", "baseline_verbose")]
          == max_tuple
          and fingerprint_rows([conflict_b, conflict_a])[("p", "m", "baseline_verbose")]
          == max_tuple)

    repo_root = Path(__file__).resolve().parent.parent.parent
    measurements_csv = (repo_root / "docs" / "research"
                        / "2026-12-stt-endpoints-measurements.csv")
    if measurements_csv.exists():
        baseline_rows = fingerprint_from_csv(measurements_csv)
        baseline_app = sum(1 for key in baseline_rows if is_app_relevant(key[2]))
        check("fingerprint-baseline-keys", len(baseline_rows) == 831,
              str(len(baseline_rows)))
        check("fingerprint-baseline-app-relevant", baseline_app == 224,
              str(baseline_app))
        baseline_text = render_fingerprint(baseline_rows)
        if DEFAULT_FINGERPRINT.exists():
            check("fingerprint-baseline-byte-identical",
                  DEFAULT_FINGERPRINT.read_text(encoding="utf-8") == baseline_text)
        else:
            check("fingerprint-baseline-file-present", False,
                  f"{DEFAULT_FINGERPRINT} missing")

    # 9) #352 shipped STT defaults from the fingerprint (offline)
    norm_cases = [
        ("openrouter-case", "https://OpenRouter.ai/api/v1",
         "https://openrouter.ai/api/v1/"),
        ("trimmed", " https://openrouter.ai/api/v1/ ",
         "https://openrouter.ai/api/v1/"),
        ("multi-slash", "https://openrouter.ai/api/v1///",
         "https://openrouter.ai/api/v1/"),
        ("empty", "", ""),
        ("blank", "   ", ""),
        ("no-scheme", "not a url", "not a url/"),
        ("path-case", "https://api.example/OpenAI/v1",
         "https://api.example/OpenAI/v1/"),
        ("scheme-case", "HTTPS://OpenRouter.ai/api/v1/",
         "https://openrouter.ai/api/v1/"),
    ]
    for label, raw, want in norm_cases:
        got = normalize_base_url(raw)
        check(f"defaults-normalize-{label}", got == want, f"{got!r} != {want!r}")

    def dcell(status, classification):
        return (str(status), classification,
                "none" if classification == OK else "bad_request", "")

    synth = {
        ("groq", "m-ok", "baseline_verbose"): dcell(200, OK),
        ("groq", "m-ok", "param_prompt"): dcell(200, OK),
        ("groq", "m-json", "baseline_verbose"): dcell(400, "http 400"),
        ("groq", "m-json", "response_format_json"): dcell(200, OK),
        ("groq", "m-json", "param_prompt"): dcell(400, "http 400"),
        ("groq", "m-json-unproven", "baseline_verbose"): dcell(400, "http 400"),
        ("groq", "m-json-unproven", "response_format_json"): dcell(404, "http 404"),
        ("groq", "m-json-unproven", "param_prompt"): dcell(200, OK),
        ("groq", "m-nothing", "baseline_verbose"): dcell(404, "http 404"),
        ("groq", "m-nothing", "param_prompt"): (
            "", "not measured (no key)", "config", ""),
        ("groq", "m-prompt-only", "param_prompt"): dcell(200, OK),
        ("groq", "m-batch:batch", "param_prompt"): dcell(400, "http 400"),
        ("groq", PROBE_MODEL, "baseline_verbose"): dcell(200, OK),
        ("groq", "", "baseline_verbose"): dcell(200, OK),
        ("opencode", "m-open", "baseline_verbose"): dcell(200, OK),
        ("opencode-go", "m-go", "baseline_verbose"): dcell(200, OK),
    }
    ents = defaults_entries(synth, "2026-12-29")
    groq_url = "https://api.groq.com/openai/v1/"
    check("defaults-verbose-prompt",
          ents[groq_url]["m-ok"] == {
              "responseFormat": "verbose_json", "prompt": True,
              "fingerprintDate": "2026-12-29"}, str(ents[groq_url].get("m-ok")))
    check("defaults-json-refusal",
          ents[groq_url]["m-json"] == {
              "responseFormat": "json", "prompt": False,
              "fingerprintDate": "2026-12-29"}, str(ents[groq_url].get("m-json")))
    check("defaults-json-unproven-omits-format",
          ents[groq_url]["m-json-unproven"] == {
              "prompt": True, "fingerprintDate": "2026-12-29"},
          str(ents[groq_url].get("m-json-unproven")))
    check("defaults-unknown-omitted", "m-nothing" not in ents[groq_url])
    check("defaults-prompt-only-omits-format",
          ents[groq_url]["m-prompt-only"] == {
              "prompt": True, "fingerprintDate": "2026-12-29"})
    check("defaults-skip-batch", "m-batch:batch" not in ents[groq_url])
    check("defaults-skip-probe-model", PROBE_MODEL not in ents[groq_url])
    check("defaults-skip-provider-level", "" not in ents[groq_url])
    check("defaults-provider-url-mapping",
          set(ents) == {
              "https://api.groq.com/openai/v1/",
              "https://opencode.ai/inference/openai/v1/",
              "https://opencode.ai/inference/go/openai/v1/"}
          and "m-open" in ents["https://opencode.ai/inference/openai/v1/"]
          and "m-go" in ents["https://opencode.ai/inference/go/openai/v1/"])
    try:
        defaults_entries({("nope", "m", "param_prompt"): dcell(200, OK)},
                         "2026-12-29")
        unknown_raised = False
    except ValueError as exc:
        unknown_raised = "nope" in str(exc)
    check("defaults-unknown-provider-raises", unknown_raised)

    reversed_synth = dict(reversed(list(synth.items())))
    defaults_text = render_defaults(defaults_entries(synth, "2026-12-29"))
    check("defaults-render-deterministic",
          defaults_text
          == render_defaults(defaults_entries(reversed_synth, "2026-12-29")))
    defaults_payload = json.loads(defaults_text)
    check("defaults-top-level-keys",
          set(defaults_payload) == {"entries", "formatVersion"}
          and defaults_payload["formatVersion"] == 1)
    check("defaults-date-on-every-entry",
          all(entry.get("fingerprintDate") == "2026-12-29"
              for bucket in defaults_payload["entries"].values()
              for entry in bucket.values()))

    def call_main(argv):
        out_buf = io.StringIO()
        err_buf = io.StringIO()
        with contextlib.redirect_stdout(out_buf), \
                contextlib.redirect_stderr(err_buf):
            try:
                rc = main(argv)
            except SystemExit as exc:
                rc = exc.code if isinstance(exc.code, int) else 2
        return rc, out_buf.getvalue(), err_buf.getvalue()

    with tempfile.TemporaryDirectory() as tmp:
        tmp_path = Path(tmp)
        synth_file = tmp_path / "fingerprint.tsv"
        synth_file.write_text(render_fingerprint(synth), encoding="utf-8")
        out_file = tmp_path / "defaults.json"
        rc, out, err = call_main([
            "defaults", "--baseline", str(synth_file),
            "--out", str(out_file), "--date", "2026-12-29"])
        check("defaults-e2e-out-file",
              rc == 0 and out == "" and err == "" and out_file.exists()
              and out_file.read_text(encoding="utf-8") == defaults_text,
              f"rc={rc} out={out!r} err={err!r}")
        rc, out, err = call_main([
            "defaults", "--baseline", str(synth_file), "--date", "2026-12-29"])
        check("defaults-e2e-stdout",
              rc == 0 and out == defaults_text and err == "",
              f"rc={rc} out={out!r} err={err!r}")
        rc, out, err = call_main([
            "defaults", "--baseline", str(synth_file), "--out", str(out_file)])
        check("defaults-missing-date-exit2",
              rc == 2 and out == "" and "--date" in err,
              f"rc={rc} err={err!r}")
        rc, out, err = call_main([
            "defaults", "--baseline", str(tmp_path / "missing.tsv"),
            "--date", "2026-12-29"])
        check("defaults-missing-baseline-exit2",
              rc == 2 and out == "" and err.startswith("defaults:"), err)
        for bad_date in ("29.12.2026", "2026-02-30"):
            rc, out, err = call_main([
                "defaults", "--baseline", str(synth_file), "--date", bad_date])
            check(f"defaults-malformed-date-{bad_date}-exit2",
                  rc == 2 and out == "" and err.startswith("defaults:"), err)
        bad_file = tmp_path / "bad.tsv"
        bad_file.write_text("not a fingerprint\n", encoding="utf-8")
        rc, out, err = call_main([
            "defaults", "--baseline", str(bad_file), "--date", "2026-12-29"])
        check("defaults-malformed-baseline-exit2",
              rc == 2 and out == "" and err.startswith("defaults:"), err)
        unknown_file = tmp_path / "unknown.tsv"
        unknown_file.write_text(
            render_fingerprint({("nope", "m", "param_prompt"): dcell(200, OK)}),
            encoding="utf-8")
        rc, out, err = call_main([
            "defaults", "--baseline", str(unknown_file), "--date", "2026-12-29"])
        check("defaults-unknown-provider-exit2",
              rc == 2 and out == "" and err.startswith("defaults:")
              and "nope" in err, err)

    if DEFAULT_FINGERPRINT.exists():
        committed_fingerprint = parse_fingerprint(
            DEFAULT_FINGERPRINT.read_text(encoding="utf-8"))
        probe_models = sorted({
            model for (provider, model, axis) in committed_fingerprint
            if axis == "error_unknown_model"})
        check("defaults-probe-model-matches-fingerprint",
              len(probe_models) == 1 and probe_models[0] == PROBE_MODEL,
              str(probe_models))
        if DEFAULT_DEFAULTS.exists():
            committed_defaults_text = DEFAULT_DEFAULTS.read_text(encoding="utf-8")
            committed_defaults = json.loads(committed_defaults_text)
            committed_dates = {
                entry.get("fingerprintDate")
                for bucket in committed_defaults.get("entries", {}).values()
                for entry in bucket.values()}
            check("defaults-committed-single-date",
                  len(committed_dates) == 1, str(committed_dates))
            committed_date = (sorted(committed_dates)[0]
                              if len(committed_dates) == 1 else "")
            regenerated = render_defaults(defaults_entries(
                committed_fingerprint, committed_date))
            check("defaults-committed-byte-identical",
                  committed_defaults_text == regenerated)
        else:
            check("defaults-committed-file-present", False,
                  f"{DEFAULT_DEFAULTS} missing")

    base_key = ("groq", "m", "baseline_verbose")
    base_cell = ("200", OK, "none", "text,usage")
    obs_key = ("groq", "m", "encoding_json")
    base = {
        base_key: base_cell,
        obs_key: ("200", OK, "none", "text"),
    }

    def never_called(_key):
        raise AssertionError("remeasure must not be called")

    code, changed, transient, infra = diff_fingerprints(base, dict(base), never_called)
    check("diff-unchanged", code == 0 and not changed and not transient
          and infra is None)

    changed_cell = ("400", "http 400", "bad_request", "")
    fresh_changed = dict(base)
    fresh_changed[base_key] = changed_cell
    calls = []

    def remeasure_same(key):
        calls.append(key)
        return changed_cell

    code, changed, transient, infra = diff_fingerprints(
        base, fresh_changed, remeasure_same)
    body = render_issue_body(changed) if changed else ""
    check("diff-confirmed-app-exit1",
          code == 1 and len(changed) == 1 and calls == [base_key]
          and not transient and infra is None)
    check("diff-body-app-section",
          "### App-relevant" in body and "### Observation" not in body
          and "- `groq` / `m` / `baseline_verbose`" in body
          and "httpStatus `200` -> `400`" in body)

    fresh_obs = dict(base)
    fresh_obs[obs_key] = changed_cell

    def remeasure_obs(key):
        return fresh_obs[key]

    code, changed, transient, infra = diff_fingerprints(
        base, fresh_obs, remeasure_obs)
    body = render_issue_body(changed) if changed else ""
    check("diff-body-observation-section",
          code == 1 and "### Observation" in body
          and "### App-relevant" not in body
          and "- `groq` / `m` / `encoding_json`" in body)

    code, changed, transient, infra = diff_fingerprints(
        base, fresh_changed, lambda key: base[key])
    check("diff-transient-revert-exit0",
          code == 0 and not changed and len(transient) == 1 and infra is None)

    code, changed, transient, infra = diff_fingerprints(
        base, fresh_changed, lambda key: ("500", "http 500", "server", ""))
    check("diff-unstable-exit2",
          code == 2 and not changed and "unstable re-measurement" in (infra or ""))

    bound_key = ("groq", "m", "limit_duration_bound")
    base_bound = dict(base)
    base_bound[bound_key] = ("200", OK, "none", "text")
    new_bound = ("413", "http 413", "too_large", "")
    fresh_bound = dict(base_bound)
    fresh_bound[bound_key] = new_bound
    code, changed, transient, infra = diff_fingerprints(
        base_bound, fresh_bound, lambda key: new_bound)
    check("diff-bound-confirmed-exit1",
          code == 1 and len(changed) == 1 and changed[0][0] == bound_key
          and bound_key[2] in APP_RELEVANT_AXES)

    for label, cell in (
        ("http-401", ("401", "http 401", "auth", "")),
        ("no-key", ("", NOT_MEASURED_NO_KEY, "config", "")),
        ("auth-base", ("400", "unclear (auth/base)", "bad_request", "")),
        ("not-checked-401", ("", "not checked (http 401)", "", "")),
    ):
        fresh_cred = dict(base)
        fresh_cred[base_key] = cell
        code, changed, transient, infra = diff_fingerprints(
            base, fresh_cred, never_called)
        check(f"diff-credential-{label}-exit2",
              code == 2 and not changed
              and "credential failure on previously working endpoint groq"
              in (infra or ""), str(infra))

    base_no_work = {("google", "", "endpoint_existence"):
                    ("404", "no endpoint", "bad_request", "")}
    fresh_no_key = {("google", "", "endpoint_existence"):
                    ("", NOT_MEASURED_NO_KEY, "config", "")}
    code, changed, transient, infra = diff_fingerprints(
        base_no_work, fresh_no_key, never_called)
    check("diff-not-measured-no-key-exit2",
          code == 2 and not changed and "not measured cell" in (infra or ""))

    fresh_budget = dict(base)
    fresh_budget[base_key] = ("", NOT_MEASURED_BUDGET, "config", "")
    code, changed, transient, infra = diff_fingerprints(
        base, fresh_budget, never_called)
    check("diff-not-measured-budget-exit2",
          code == 2 and not changed and "not measured cell" in (infra or ""))

    fresh_network = dict(base)
    fresh_network[base_key] = ("", "network error", "network", "")
    code, changed, transient, infra = diff_fingerprints(
        base, fresh_network, never_called)
    check("diff-network-error-exit2",
          code == 2 and not changed and "network error" in (infra or ""))

    # 8) #347 wrapper error mapping and parser defaults
    with tempfile.TemporaryDirectory() as tmp:
        tmp_path = Path(tmp)
        baseline_file = tmp_path / "baseline.tsv"
        baseline_file.write_text(render_fingerprint(base), encoding="utf-8")
        args = build_parser().parse_args([
            "fingerprint", "--diff", "--out", str(tmp_path / "out"),
            "--baseline", str(baseline_file)])

        def raising_measure(_key):
            raise RuntimeError(f"boom with {fake_secret}")

        out_buf = io.StringIO()
        err_buf = io.StringIO()
        with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
            rc = cmd_fingerprint(args, _measure=raising_measure)
        check("wrapper-exception-exit2-no-body",
              rc == 2 and out_buf.getvalue() == "" and "boom" in err_buf.getvalue())
        check("wrapper-exception-redacted",
              fake_secret not in err_buf.getvalue() and REDACTED in err_buf.getvalue(),
              err_buf.getvalue())

        def sys_exit_measure(_key):
            raise SystemExit("missing credentials file")

        out_buf = io.StringIO()
        err_buf = io.StringIO()
        with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
            rc = cmd_fingerprint(args, _measure=sys_exit_measure)
        check("wrapper-systemexit-exit2-no-body",
              rc == 2 and out_buf.getvalue() == ""
              and "missing credentials file" in err_buf.getvalue())

        def unchanged_measure(key):
            return base[key]

        out_buf = io.StringIO()
        err_buf = io.StringIO()
        with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
            rc = cmd_fingerprint(args, _measure=unchanged_measure)
        check("wrapper-exit0-no-change",
              rc == 0
              and out_buf.getvalue().strip()
              == "fingerprint: no change (2 cells compared, 0 transient)"
              and err_buf.getvalue() == "",
              f"rc={rc} out={out_buf.getvalue()!r} err={err_buf.getvalue()!r}")

        def confirmed_measure(key):
            return changed_cell if key == base_key else base[key]

        out_buf = io.StringIO()
        err_buf = io.StringIO()
        with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
            rc = cmd_fingerprint(args, _measure=confirmed_measure)
        check("wrapper-exit1-confirmed-body",
              rc == 1
              and "## Confirmed STT provider changes" in out_buf.getvalue()
              and "### App-relevant" in out_buf.getvalue()
              and "httpStatus `200` -> `400`" in out_buf.getvalue()
              and err_buf.getvalue() == "",
              f"rc={rc} out={out_buf.getvalue()!r} err={err_buf.getvalue()!r}")

        empty_args = build_parser().parse_args([
            "fingerprint", "--diff", "--out", str(tmp_path / "out"),
            "--baseline", str(baseline_file), "--endpoint", "no-such-provider"])
        out_buf = io.StringIO()
        err_buf = io.StringIO()
        with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
            rc = cmd_fingerprint(empty_args, _measure=never_called)
        check("wrapper-empty-scope-exit2",
              rc == 2 and out_buf.getvalue() == ""
              and "empty scope" in err_buf.getvalue(),
              f"rc={rc} out={out_buf.getvalue()!r} err={err_buf.getvalue()!r}")

    parsed = build_parser().parse_args(["fingerprint", "--diff", "--out", "x"])
    check("parser-fingerprint-default-budget",
          abs(parsed.budget_usd - 0.20) < 1e-9, str(parsed.budget_usd))
    parsed = build_parser().parse_args([
        "fingerprint", "--diff", "--out", "x", "--budget-usd", "0.05"])
    check("parser-fingerprint-explicit-budget",
          abs(parsed.budget_usd - 0.05) < 1e-9, str(parsed.budget_usd))
    parsed = build_parser().parse_args(["matrix", "--out", "x"])
    check("parser-matrix-default-budget",
          abs(parsed.budget_usd - HARD_CAP_USD) < 1e-9, str(parsed.budget_usd))

    out_buf = io.StringIO()
    err_buf = io.StringIO()
    with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
        rc = main(["fingerprint", "--diff"])
    check("fingerprint-diff-requires-out",
          rc == 2 and out_buf.getvalue() == "" and "--out" in err_buf.getvalue())
    out_buf = io.StringIO()
    err_buf = io.StringIO()
    with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
        rc = main(["fingerprint"])
    check("fingerprint-requires-mode", rc == 2 and out_buf.getvalue() == "")
    out_buf = io.StringIO()
    err_buf = io.StringIO()
    with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
        rc = main(["fingerprint", "--from-csv", "x", "--diff", "--out", "y"])
    check("fingerprint-modes-exclusive", rc == 2 and out_buf.getvalue() == "")

    if failures:
        print(f"\n{len(failures)} check(s) FAILED: {', '.join(failures)}")
        return 1
    print("\nall self-test checks PASS (offline, no network)")
    return 0


# --------------------------------------------------------------------------
# CLI
# --------------------------------------------------------------------------

class _ProbeParser(argparse.ArgumentParser):
    """Root parser that applies the per-subcommand budget default.

    The shared ``--budget-usd`` action has to stay SUPPRESS on the
    subparsers (argparse parses subcommands into a fresh namespace, so a
    non-SUPPRESS default there would overwrite a cap passed before the
    subcommand). The default is therefore applied here when no cap was
    supplied anywhere.
    """

    def parse_args(self, args=None, namespace=None):
        parsed = super().parse_args(args, namespace)
        if not hasattr(parsed, "budget_usd"):
            if getattr(parsed, "cmd", None) == "fingerprint":
                parsed.budget_usd = FINGERPRINT_CAP_USD
            else:
                parsed.budget_usd = HARD_CAP_USD
        return parsed


def build_parser():
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--budget-usd", type=float, default=argparse.SUPPRESS,
                        help="hard total cap in USD over all runs "
                             "(default 15; fingerprint 0.20)")
    common.add_argument("--timeout", type=float, default=argparse.SUPPRESS,
                        help="per-request timeout in seconds (default 120)")
    common.add_argument("--verbose", action="store_true",
                        default=argparse.SUPPRESS)

    parser = _ProbeParser(
        prog=PROG, description="Non-streaming STT endpoint probe harness (#332)",
        parents=[common])
    parser.set_defaults(timeout=DEFAULT_TIMEOUT, verbose=False)
    parser.add_argument("--self-test", action="store_true",
                        help="run the offline checks and exit")
    sub = parser.add_subparsers(dest="cmd",
                                parser_class=argparse.ArgumentParser)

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

    p = sub.add_parser("fingerprint",
                       help="provider fingerprint from CSV or live drift diff",
                       parents=[common])
    p.add_argument("--from-csv", dest="from_csv", default=None,
                   help="build the fingerprint offline from a measurement CSV")
    p.add_argument("--diff", action="store_true",
                   help="measure fresh and compare with the baseline")
    p.add_argument("--out", default=None,
                   help="fingerprint file (--from-csv) or fresh work dir (--diff)")
    p.add_argument("--baseline", default=str(DEFAULT_FINGERPRINT))
    p.add_argument("--endpoint", default="", help="comma list filter")
    p.add_argument("--model", default="", help="comma list filter")
    p.add_argument("--axis", default="", help="comma list filter")
    p.set_defaults(func=cmd_fingerprint)

    p = sub.add_parser("defaults",
                       help="shipped STT defaults from the committed fingerprint",
                       parents=[common])
    p.add_argument("--baseline", default=str(DEFAULT_FINGERPRINT))
    p.add_argument("--out", default=None,
                   help="defaults JSON file (stdout when omitted)")
    p.add_argument("--date", required=True,
                   help="fingerprint date YYYY-MM-DD (required, no default)")
    p.set_defaults(func=cmd_defaults)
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
