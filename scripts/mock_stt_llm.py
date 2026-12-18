#!/usr/bin/env python3
"""Local mock STT/LLM endpoint for scripts/screenshots.sh (#300).

Speaks the small OpenAI-compatible surface the app uses:
  * GET  /v1/models
  * POST /v1/audio/transcriptions  (multipart; body is ignored)
  * POST /v1/chat/completions      (fixed polished text + headline)

Plus two loopback-only control endpoints used by the screenshot driver:
  * POST /__control  merge JSON settings (delays, status codes, texts)
  * GET  /__stats    request counters + current settings
  * POST /__reset    zero the counters

The server never logs request headers or bodies (tokens and dictated text stay
out of the log). It is stdlib-only, deterministic and bound to localhost; the
Android emulator reaches it as 10.0.2.2.

Usage:
  python3 scripts/mock_stt_llm.py --port 8765
"""

from __future__ import annotations

import argparse
import json
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any

DEFAULT_TRANSCRIPT = (
    "uh so we agreed to move the release to thursday "
    "and keep the friday review short"
)
DEFAULT_POLISHED = (
    "We agreed to move the release to Thursday and keep the Friday review short."
)
DEFAULT_SUMMARY = "Release moves to Thursday"

MUTABLE_KEYS = {
    "transcript",
    "polished",
    "summary",
    "stt_delay_ms",
    "llm_delay_ms",
    "stt_status",
    "llm_status",
}


class State:
    def __init__(self, transcript: str, polished: str, summary: str) -> None:
        self.lock = threading.Lock()
        self.config: dict[str, Any] = {
            "transcript": transcript,
            "polished": polished,
            "summary": summary,
            "stt_delay_ms": 0,
            "llm_delay_ms": 0,
            "stt_status": 200,
            "llm_status": 200,
        }
        self.stats = {
            "stt_requests": 0,
            "llm_requests": 0,
            "models_requests": 0,
            "control_requests": 0,
        }


def read_body(handler: BaseHTTPRequestHandler) -> bytes:
    length = handler.headers.get("Content-Length")
    if length:
        return handler.rfile.read(int(length))
    if handler.headers.get("Transfer-Encoding", "").lower() == "chunked":
        chunks: list[bytes] = []
        while True:
            line = handler.rfile.readline().strip()
            size = int(line.split(b";", 1)[0] or b"0", 16)
            if size == 0:
                handler.rfile.readline()
                break
            chunks.append(handler.rfile.read(size))
            handler.rfile.read(2)  # CRLF
        return b"".join(chunks)
    return b""


def send_json(handler: BaseHTTPRequestHandler, status: int, payload: Any) -> None:
    body = json.dumps(payload).encode("utf-8")
    handler.send_response(status)
    handler.send_header("Content-Type", "application/json")
    handler.send_header("Content-Length", str(len(body)))
    handler.end_headers()
    handler.wfile.write(body)


class Handler(BaseHTTPRequestHandler):
    server_version = "ScreenshotMock/1.0"
    protocol_version = "HTTP/1.1"

    state: State  # assigned on the server instance

    def log_message(self, fmt: str, *args: Any) -> None:
        # Path + status only; never headers, bodies, or tokens.
        sys.stderr.write("mock: %s %s\n" % (self.command, self.path.split("?", 1)[0]))
        sys.stderr.flush()

    @property
    def state_obj(self) -> State:
        return self.server.state  # type: ignore[attr-defined]

    def _send_error_json(self, status: int, message: str) -> None:
        send_json(self, status, {"error": {"message": message, "type": "mock_error"}})

    def do_GET(self) -> None:  # noqa: N802
        path = self.path.split("?", 1)[0]
        if path == "/__stats":
            with self.state_obj.lock:
                self.state_obj.stats["control_requests"] += 1
                payload = {
                    "config": dict(self.state_obj.config),
                    "stats": dict(self.state_obj.stats),
                }
            send_json(self, 200, payload)
            return
        if path in ("/v1/models", "/models"):
            with self.state_obj.lock:
                self.state_obj.stats["models_requests"] += 1
            send_json(
                self,
                200,
                {
                    "object": "list",
                    "data": [
                        {"id": "whisper-large-v3", "object": "model", "owned_by": "mock"},
                        {"id": "gpt-4o-mini", "object": "model", "owned_by": "mock"},
                    ],
                },
            )
            return
        self._send_error_json(404, "unknown path")

    def do_POST(self) -> None:  # noqa: N802
        path = self.path.split("?", 1)[0]
        body = read_body(self)

        if path == "/__control":
            try:
                update = json.loads(body.decode("utf-8") or "{}")
            except (UnicodeDecodeError, json.JSONDecodeError):
                self._send_error_json(400, "invalid json")
                return
            if not isinstance(update, dict):
                self._send_error_json(400, "expected object")
                return
            with self.state_obj.lock:
                self.state_obj.stats["control_requests"] += 1
                for key, value in update.items():
                    if key in MUTABLE_KEYS:
                        self.state_obj.config[key] = value
                config = dict(self.state_obj.config)
            send_json(self, 200, {"config": config})
            return

        if path == "/__reset":
            with self.state_obj.lock:
                for key in self.state_obj.stats:
                    self.state_obj.stats[key] = 0
            send_json(self, 200, {"ok": True})
            return

        if path in ("/v1/audio/transcriptions", "/audio/transcriptions"):
            with self.state_obj.lock:
                self.state_obj.stats["stt_requests"] += 1
                config = dict(self.state_obj.config)
            delay = max(0, int(config.get("stt_delay_ms", 0) or 0))
            if delay:
                time.sleep(delay / 1000.0)
            status = int(config.get("stt_status", 200) or 200)
            if status != 200:
                self._send_error_json(status, "mock STT refusal")
                return
            send_json(
                self,
                200,
                {
                    "text": str(config.get("transcript", DEFAULT_TRANSCRIPT)),
                    "language": "en",
                    "language_probability": 0.99,
                },
            )
            return

        if path in ("/v1/chat/completions", "/chat/completions"):
            with self.state_obj.lock:
                self.state_obj.stats["llm_requests"] += 1
                config = dict(self.state_obj.config)
            try:
                request = json.loads(body.decode("utf-8") or "{}")
            except (UnicodeDecodeError, json.JSONDecodeError):
                request = {}
            messages = request.get("messages") if isinstance(request, dict) else None
            system_text = ""
            if isinstance(messages, list):
                for message in messages:
                    if (
                        isinstance(message, dict)
                        and message.get("role") == "system"
                        and isinstance(message.get("content"), str)
                    ):
                        system_text = message["content"]
                        break
            is_summary = "headline" in system_text.lower()
            delay = max(0, int(config.get("llm_delay_ms", 0) or 0))
            if delay:
                time.sleep(delay / 1000.0)
            status = int(config.get("llm_status", 200) or 200)
            if status != 200:
                self._send_error_json(status, "mock LLM refusal")
                return
            content = (
                str(config.get("summary", DEFAULT_SUMMARY))
                if is_summary
                else str(config.get("polished", DEFAULT_POLISHED))
            )
            send_json(
                self,
                200,
                {
                    "id": "chatcmpl-mock",
                    "object": "chat.completion",
                    "choices": [
                        {
                            "index": 0,
                            "message": {"role": "assistant", "content": content},
                            "finish_reason": "stop",
                        }
                    ],
                },
            )
            return

        self._send_error_json(404, "unknown path")


class Server(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True

    def __init__(self, address: tuple[str, int], state: State) -> None:
        super().__init__(address, Handler)
        self.state = state


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description="Mock STT/LLM server for screenshots")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--transcript", default=DEFAULT_TRANSCRIPT)
    parser.add_argument("--polished", default=DEFAULT_POLISHED)
    parser.add_argument("--summary", default=DEFAULT_SUMMARY)
    args = parser.parse_args(argv)

    state = State(args.transcript, args.polished, args.summary)
    server = Server((args.host, args.port), state)
    sys.stderr.write(f"mock: listening on {args.host}:{args.port}\n")
    sys.stderr.flush()
    try:
        server.serve_forever(poll_interval=0.2)
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
