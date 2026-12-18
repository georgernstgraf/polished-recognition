#!/usr/bin/env python3
"""Feed a WAV fixture into the Android emulator microphone via gRPC (#300).

Uses the emulator's own `EmulatorController.injectAudio` client-streaming RPC
(plaintext HTTP/2 + gRPC framing + the three tiny protobuf messages, all
hand-written with the Python standard library — no grpcio/protobuf modules).

Why this path: on a headless API-35 emulator the virtio-snd input card does
not deliver microphone PCM (the guest HAL logs `pcm_readi was late delivering
frames, inserting ... of silence`). Booting with `-feature -VirtioSndCard`
switches the guest to the HDA sound card, whose capture path works; the
emulator's gRPC audio forwarder then injects real PCM into that microphone.
No host PulseAudio/microphone is involved.

Usage (as a module):
    from emu_audio_inject import AudioInjector, InjectorError
    inj = AudioInjector(grpc_port=8554, wav_path="samples/screenshot/...wav")
    inj.start()
    ...
    inj.stop()
"""

from __future__ import annotations

import array
import select
import socket
import sys
import threading
import time
import wave

SAMPLE_RATE = 16_000
CHUNK_MS = 20


class InjectorError(RuntimeError):
    pass


def _hpack_int(value: int, prefix_bits: int, pattern: int = 0) -> bytes:
    max_prefix = (1 << prefix_bits) - 1
    if value < max_prefix:
        return bytes([pattern | value])
    out = bytearray([pattern | max_prefix])
    value -= max_prefix
    while value >= 128:
        out.append((value & 0x7F) | 0x80)
        value >>= 7
    out.append(value)
    return bytes(out)


def _hpack_str(value: bytes) -> bytes:
    return _hpack_int(len(value), 7, 0) + value


def _request_headers(port: int) -> bytes:
    path = b"/android.emulation.control.EmulatorController/injectAudio"
    out = bytearray()
    out += b"\x83"  # indexed: :method POST
    out += b"\x86"  # indexed: :scheme http
    out += _hpack_int(4, 4, 0) + _hpack_str(path)  # :path
    out += _hpack_int(1, 4, 0) + _hpack_str(f"127.0.0.1:{port}".encode())
    out += _hpack_int(31, 4, 0) + _hpack_str(b"application/grpc")  # content-type
    out += _hpack_int(0, 4, 0) + _hpack_str(b"te") + _hpack_str(b"trailers")
    return bytes(out)


def _varint(value: int) -> bytes:
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            return bytes(out)


def _field_varint(number: int, value: int) -> bytes:
    return _varint((number << 3) | 0) + _varint(value)


def _field_bytes(number: int, data: bytes) -> bytes:
    return _varint((number << 3) | 2) + _varint(len(data)) + data


def _frame(frame_type: int, flags: int, stream_id: int, payload: bytes = b"") -> bytes:
    return (
        len(payload).to_bytes(3, "big")
        + bytes([frame_type, flags])
        + (stream_id & 0x7FFFFFFF).to_bytes(4, "big")
        + payload
    )


def read_wav_16k_mono(path: str) -> bytes:
    """Return 16-bit little-endian mono 16-kHz PCM from a WAV file."""
    try:
        wav = wave.open(path, "rb")
    except (OSError, wave.Error) as exc:
        raise InjectorError(f"cannot open WAV fixture: {exc}") from exc
    with wav:
        channels = wav.getnchannels()
        width = wav.getsampwidth()
        rate = wav.getframerate()
        frames = wav.getnframes()
        raw = wav.readframes(frames)
    if width != 2:
        raise InjectorError("fixture must be 16-bit PCM WAV")
    if channels not in (1, 2):
        raise InjectorError("fixture must be mono or stereo WAV")
    if frames <= 0 or not raw:
        raise InjectorError("fixture contains no audio frames")

    if channels == 1 and rate == SAMPLE_RATE:
        return raw

    samples = array.array("h")
    samples.frombytes(raw)
    if sys.byteorder != "little":
        samples.byteswap()
    if channels == 2:
        samples = array.array(
            "h",
            (
                (samples[i] + samples[i + 1]) // 2
                for i in range(0, len(samples) - 1, 2)
            ),
        )
    if rate != SAMPLE_RATE:
        out_len = max(1, int(len(samples) * SAMPLE_RATE / rate))
        step = rate / SAMPLE_RATE
        resampled = array.array("h")
        last = len(samples) - 1
        for i in range(out_len):
            pos = i * step
            lo = int(pos)
            frac = pos - lo
            if frac == 0 or lo >= last:
                resampled.append(samples[min(lo, last)])
            else:
                resampled.append(
                    int(samples[lo] * (1.0 - frac) + samples[lo + 1] * frac)
                )
        samples = resampled
    if sys.byteorder != "little":
        samples.byteswap()
    return samples.tobytes()


class AudioInjector:
    """Background gRPC `injectAudio` streamer for one recording state."""

    def __init__(self, grpc_port: int, wav_path: str, chunk_ms: int = CHUNK_MS):
        self.grpc_port = int(grpc_port)
        self.pcm = read_wav_16k_mono(wav_path)
        self.chunk_bytes = SAMPLE_RATE * 2 * chunk_ms // 1000
        self.chunk_bytes -= self.chunk_bytes % 2
        if self.chunk_bytes <= 0:
            raise InjectorError("chunk_ms too small")
        self.chunk_us = int(self.chunk_bytes / (SAMPLE_RATE * 2) * 1_000_000)
        self._stop = threading.Event()
        self._ready = threading.Event()
        self._error: str | None = None
        self._thread: threading.Thread | None = None
        self._sock: socket.socket | None = None
        self._buf = b""
        self._conn_window = 65_535
        self._stream_window = 65_535
        self._server_initial_window = 65_535
        self._closed = False
        self._sent = 0

    # --------------------------------------------------------------- lifecycle
    def start(self, timeout: float = 10.0) -> None:
        if self._thread is not None:
            raise InjectorError("injector already started")
        self._thread = threading.Thread(
            target=self._run, name="emu-audio-injector", daemon=True
        )
        self._thread.start()
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            if self._error is not None:
                raise InjectorError(self._error)
            if self._ready.is_set():
                return
            if not self._thread.is_alive():
                raise InjectorError(self._error or "injector thread exited early")
            time.sleep(0.02)
        self.stop()
        raise InjectorError(
            f"timed out connecting to emulator gRPC on 127.0.0.1:{self.grpc_port} "
            "(start the emulator with -grpc and -feature -VirtioSndCard)"
        )

    def stop(self, timeout: float = 4.0) -> None:
        self._stop.set()
        if self._thread is not None and self._thread is not threading.current_thread():
            self._thread.join(timeout=timeout)

    @property
    def error(self) -> str | None:
        return self._error

    # ------------------------------------------------------------------ socket
    def _connect(self) -> None:
        deadline = time.monotonic() + 8.0
        last_error: Exception | None = None
        while not self._stop.is_set() and time.monotonic() < deadline:
            try:
                sock = socket.create_connection(
                    ("127.0.0.1", self.grpc_port), timeout=1.0
                )
                sock.setblocking(False)
                self._sock = sock
                self._send_all(b"PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n")
                self._send_all(_frame(4, 0, 0))  # client SETTINGS
                self._send_all(
                    _frame(1, 4, 1, _request_headers(self.grpc_port))  # HEADERS
                )
                return
            except OSError as exc:
                last_error = exc
                self._stop.wait(0.2)
        raise InjectorError(
            f"emulator gRPC not reachable on 127.0.0.1:{self.grpc_port}: {last_error}"
        )

    def _send_all(self, data: bytes, *, force: bool = False) -> None:
        if self._sock is None:
            raise InjectorError("socket not connected")
        view = memoryview(data)
        while view:
            if self._stop.is_set() and not force:
                return
            try:
                sent = self._sock.send(view)
                view = view[sent:]
            except BlockingIOError:
                self._pump(0.05)

    def _close_socket(self) -> None:
        if self._sock is not None:
            try:
                self._sock.close()
            except OSError:
                pass
            self._sock = None

    # -------------------------------------------------------------- HTTP/2 I/O
    def _pump(self, timeout: float = 0.0) -> None:
        if self._sock is None or self._closed:
            if timeout:
                self._stop.wait(timeout)
            return
        try:
            readable, _, _ = select.select([self._sock], [], [], timeout)
        except (OSError, ValueError):
            return
        if not readable:
            return
        try:
            data = self._sock.recv(65536)
        except BlockingIOError:
            return
        except OSError as exc:
            self._error = f"gRPC socket error: {exc}"
            self._closed = True
            return
        if not data:
            self._closed = True
            return
        self._buf += data
        while len(self._buf) >= 9:
            length = int.from_bytes(self._buf[0:3], "big")
            if len(self._buf) < 9 + length:
                break
            frame_type = self._buf[3]
            flags = self._buf[4]
            stream_id = int.from_bytes(self._buf[5:9], "big") & 0x7FFFFFFF
            payload = self._buf[9 : 9 + length]
            self._buf = self._buf[9 + length :]
            self._handle(frame_type, flags, stream_id, payload)
            if frame_type in (0, 1) and stream_id == 1 and (flags & 0x1):
                self._closed = True  # server ended the injectAudio stream

    def _handle(self, frame_type: int, flags: int, stream_id: int, payload: bytes) -> None:
        if frame_type == 4:  # SETTINGS
            if not (flags & 1):
                if stream_id == 0:
                    for i in range(0, len(payload) - 5, 6):
                        ident = int.from_bytes(payload[i : i + 2], "big")
                        value = int.from_bytes(payload[i + 2 : i + 6], "big")
                        if ident == 4:  # INITIAL_WINDOW_SIZE
                            delta = value - self._server_initial_window
                            self._server_initial_window = value
                            self._stream_window += delta
                self._send_all(_frame(4, 1, 0))  # SETTINGS ACK
        elif frame_type == 8:  # WINDOW_UPDATE
            inc = int.from_bytes(payload[:4], "big") & 0x7FFFFFFF
            if stream_id == 0:
                self._conn_window += inc
            elif stream_id == 1:
                self._stream_window += inc
        elif frame_type == 6:  # PING
            if not (flags & 1):
                self._send_all(_frame(6, 1, 0, payload))
        elif frame_type == 3:  # RST_STREAM
            code = int.from_bytes(payload[:4], "big")
            self._error = f"injectAudio RST_STREAM code {code}"
            self._closed = True
        elif frame_type == 7:  # GOAWAY
            self._error = "injectAudio GOAWAY"
            self._closed = True

    # ------------------------------------------------------------------ packets
    def _packet(self, audio: bytes, timestamp_us: int) -> bytes:
        fmt = (
            _field_varint(1, SAMPLE_RATE)
            + _field_varint(2, 0)  # Mono
            + _field_varint(3, 1)  # AUD_FMT_S16
            + _field_varint(4, 0)  # MODE_UNSPECIFIED (backpressured)
        )
        message = (
            _field_bytes(1, fmt)
            + _field_varint(2, timestamp_us)
            + _field_bytes(3, audio)
        )
        return b"\x00" + len(message).to_bytes(4, "big") + message

    def _run(self) -> None:
        try:
            self._connect()
            idx = 0
            timestamp = int(time.time() * 1_000_000)
            next_send = time.monotonic()
            while not self._stop.is_set() and not self._closed:
                self._pump(0)
                if self._closed:
                    break
                if idx + self.chunk_bytes > len(self.pcm):
                    idx = 0
                chunk = self.pcm[idx : idx + self.chunk_bytes]
                idx += len(chunk)
                grpc_message = self._packet(chunk, timestamp)
                timestamp += self.chunk_us
                need = len(grpc_message)
                while (
                    not self._stop.is_set()
                    and not self._closed
                    and (self._conn_window < need or self._stream_window < need)
                ):
                    self._pump(0.05)
                if self._stop.is_set() or self._closed:
                    break
                self._send_all(_frame(0, 0, 1, grpc_message))
                self._conn_window -= need
                self._stream_window -= need
                self._sent += 1
                if self._sent == 1:
                    self._ready.set()
                next_send += self.chunk_us / 1_000_000
                while not self._stop.is_set() and not self._closed:
                    remaining = next_send - time.monotonic()
                    if remaining <= 0:
                        break
                    self._pump(min(remaining, 0.05))
                if next_send < time.monotonic() - 0.5:
                    next_send = time.monotonic()
            self._ready.set()  # avoid start() waiting if we stopped early
        except InjectorError as exc:
            self._error = str(exc)
            self._ready.set()
        except Exception as exc:  # keep failures visible to the driver
            self._error = f"audio injector failed: {exc}"
            self._ready.set()
        finally:
            if self._sock is not None and not self._closed:
                try:
                    self._send_all(_frame(0, 1, 1, b""), force=True)  # DATA END_STREAM
                    deadline = time.monotonic() + 1.0
                    while time.monotonic() < deadline and not self._closed:
                        self._pump(0.1)
                except Exception:
                    pass
            self._close_socket()
            self._ready.set()
