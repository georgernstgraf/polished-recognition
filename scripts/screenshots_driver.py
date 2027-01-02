#!/usr/bin/env python3
"""On-emulator driver for scripts/screenshots.sh (#300).

Drives a clean install of the release APK on the emulator via adb and writes
PNG screenshots for all states in light and dark mode, plus a manifest.json.
The logical screen size comes from `--resolution WxH` (default 1080x2400, the
API-35 phone profile); layout interactions go through view ids and bounds from
`uiautomator dump`, never fixed pixel coordinates, so foldable sizes work too.
Pure stdlib.

Exit codes: 0 = all captures verified, 1 = capture/verification failure,
2 = environment problem (adb/device/resolution/mock unreachable).

Provider settings are read from the environment by the parent script (never
logged here). Seeding happens through the app's own UI, because the Play
Store API-35 image is not rootable (`adb root` fails) — no root required.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shlex
import struct
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Iterable

from emu_audio_inject import AudioInjector, InjectorError

PACKAGE = "com.georgernstgraf.polishedrecognition"
IME_COMPONENT = f"{PACKAGE}/.service.PolishedVoiceInputIME"
WORKBENCH = f"{PACKAGE}/.ui.WorkbenchActivity"
DEFAULT_RESOLUTION = (1080, 2400)

SEED_RAW = (
    "uh so we agreed to move the release to thursday "
    "and keep the friday review short"
)

STATE_ORDER = [
    "ime-idle",
    "ime-recording",
    "ime-paused",
    "ime-processing",
    "workbench-empty",
    "workbench-stored",
    "workbench-raw-open",
    "workbench-polished-open",
    "workbench-leftover",
    "settings",
    "settings-providers",
    "settings-prompts",
    "settings-output",
    "settings-advanced",
    "settings-advanced-config",
    "help",
]


class EnvError(RuntimeError):
    pass


class CaptureError(RuntimeError):
    pass


class Driver:
    def __init__(
        self,
        serial: str,
        out: Path,
        mock_url: str,
        fixture: str,
        avd: str,
        *,
        grpc_port: int = 8554,
        fixture_path: str = "",
        log_dir: Path | None = None,
        resolution: tuple[int, int] = DEFAULT_RESOLUTION,
    ) -> None:
        self.serial = serial
        self.out = out
        self.mock_url = mock_url.rstrip("/")
        self.fixture = fixture
        self.fixture_path = fixture_path or fixture
        self.avd = avd
        self.grpc_port = grpc_port
        self.resolution = resolution
        # On foldable AVDs two physical displays exist and plain `screencap`
        # prints a "[Warning] Multiple displays ..." line into stdout before
        # the PNG (and defaults to the inner display even when folded). The
        # active display's SurfaceFlinger id is resolved in preflight.
        self.display_id: str | None = None
        self.adb = ["adb", "-s", serial]
        self.entries: list[dict[str, str]] = []
        self.provider_mode = os.environ.get("SCREENSHOTS_PROVIDER_MODE", "mock")
        self.real_stt = os.environ.get("SCREENSHOTS_STT_REAL", "0") == "1"
        self.real_llm = os.environ.get("SCREENSHOTS_LLM_REAL", "0") == "1"
        self._provider_configured = False
        self._injector: AudioInjector | None = None
        # #333: system-toast gate — set by probe_toast_gate(); False keeps
        # the conservative sleeps as the fallback on API levels whose System
        # UI does not expose the toast window.
        self.toast_gate_active = True
        if log_dir is None:
            log_dir = Path(tempfile.mkdtemp(prefix="polished-screenshots-logs."))
        log_dir.mkdir(parents=True, exist_ok=True)
        self.log_path = log_dir / "driver.log"
        self._log_file = self.log_path.open("a", encoding="utf-8")

    # ------------------------------------------------------------------ util
    def log(self, message: str) -> None:
        line = f"[{time.strftime('%H:%M:%S')}] {message}"
        print(line, flush=True)
        self._log_file.write(line + "\n")
        self._log_file.flush()

    def run(
        self,
        args: list[str],
        *,
        timeout: float = 60.0,
        check: bool = True,
        label: str | None = None,
    ) -> subprocess.CompletedProcess[str]:
        try:
            proc = subprocess.run(
                args,
                text=True,
                capture_output=True,
                timeout=timeout,
            )
        except subprocess.TimeoutExpired as exc:
            raise CaptureError(f"command timed out ({label or args[0]})") from exc
        if check and proc.returncode != 0:
            detail = (proc.stderr or proc.stdout or "").strip()
            # Never echo arguments/payloads: only the label and short exit info.
            raise CaptureError(
                f"command failed (exit {proc.returncode}, {label or args[0]}): {detail[:200]}"
            )
        return proc

    def shell(self, command: str, *, timeout: float = 30.0, check: bool = True, label: str | None = None) -> str:
        proc = self.run(self.adb + ["shell", command], timeout=timeout, check=check, label=label)
        return proc.stdout.replace("\r", "")

    def shell_args(self, args: Iterable[str], *, timeout: float = 30.0, check: bool = True, label: str | None = None) -> str:
        proc = self.run(self.adb + ["shell", *args], timeout=timeout, check=check, label=label)
        return proc.stdout.replace("\r", "")

    def adb_exec_out(self, args: list[str], *, timeout: float = 30.0, label: str | None = None) -> bytes:
        proc = subprocess.run(self.adb + ["exec-out", *args], capture_output=True, timeout=timeout)
        if proc.returncode != 0:
            raise CaptureError(f"adb exec-out failed ({label or args[0]})")
        return proc.stdout

    def sleep(self, seconds: float) -> None:
        time.sleep(seconds)

    # ----------------------------------------------------------- environment
    def preflight(self) -> None:
        if self.run(self.adb + ["get-state"], check=False).returncode != 0:
            raise EnvError(f"device {self.serial} is not reachable via adb")
        boot = self.shell("getprop sys.boot_completed", check=False).strip()
        if boot != "1":
            raise EnvError(f"device {self.serial} is not booted (sys.boot_completed={boot!r})")
        size = self.shell("wm size").strip()
        density = self.shell("wm density").strip()
        self.log(f"device {self.serial}: {size}; {density}")
        want = f"{self.resolution[0]}x{self.resolution[1]}"
        if want not in size:
            raise EnvError(f"expected {want} screen, got: {size}")
        self.display_id = self.active_display_id()
        if self.display_id:
            self.log(f"multi-display device: capturing display id {self.display_id}")
        # Keep the emulator awake and animations deterministic.
        self.shell("svc power stayon true", check=False)
        self.shell("settings put system screen_off_timeout 2147483647", check=False)
        for key in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
            self.shell(f"settings put global {key} 0", check=False)
        self.shell("settings put secure show_ime_with_hard_keyboard 1", check=False)
        self.wake()

    def active_display_id(self) -> str | None:
        """Return the active display id on a multi-display (foldable) device.

        Plain `screencap` warns on stdout when several displays exist and
        targets the default one, which is wrong while folded. Returns None on
        a single-display device so the phone path stays unchanged.
        """
        out = self.shell("dumpsys display", check=False)
        infos = [line for line in out.splitlines() if "DisplayDeviceInfo{" in line]
        if len(infos) <= 1:
            return None
        for line in infos:
            if " state ON," in line:
                match = re.search(r'uniqueId="(?:local:)?(\d+)"', line)
                if match:
                    return match.group(1)
        return None

    def wake(self) -> None:
        if "mWakefulness=Asleep" in self.shell("dumpsys power", check=False):
            self.shell("input keyevent KEYCODE_WAKEUP", check=False)
        self.shell("wm dismiss-keyguard", check=False)
        self.shell("input keyevent 82", check=False)

    def mock_control(self, **updates: object) -> None:
        if not self.mock_url:
            return
        body = json.dumps(updates).encode("utf-8")
        req = urllib.request.Request(
            self.mock_url + "/__control",
            data=body,
            method="POST",
            headers={"Content-Type": "application/json"},
        )
        try:
            with urllib.request.urlopen(req, timeout=5) as response:
                response.read()
        except (urllib.error.URLError, OSError) as exc:
            raise EnvError(f"mock control endpoint unreachable: {exc}") from exc

    def mock_stats(self) -> dict[str, object]:
        try:
            with urllib.request.urlopen(self.mock_url + "/__stats", timeout=5) as response:
                return json.loads(response.read().decode("utf-8"))
        except (urllib.error.URLError, OSError, json.JSONDecodeError) as exc:
            raise EnvError(f"mock stats endpoint unreachable: {exc}") from exc

    def mock_reset(self) -> None:
        try:
            req = urllib.request.Request(self.mock_url + "/__reset", data=b"", method="POST")
            with urllib.request.urlopen(req, timeout=5) as response:
                response.read()
        except (urllib.error.URLError, OSError) as exc:
            raise EnvError(f"mock reset endpoint unreachable: {exc}") from exc

    def wait_for(self, predicate, timeout: float, description: str, interval: float = 0.4):
        deadline = time.monotonic() + timeout
        last_error: Exception | None = None
        while time.monotonic() < deadline:
            try:
                value = predicate()
                if isinstance(value, ET.Element) or value:
                    return value
            except Exception as exc:  # transient UI dump / adb hiccups
                last_error = exc
            time.sleep(interval)
        suffix = f" ({last_error})" if last_error else ""
        raise CaptureError(f"timeout waiting for {description}{suffix}")

    def wait_stat(self, key: str, at_least: int, timeout: float, description: str) -> None:
        def check() -> bool:
            stats = self.mock_stats()
            return int(stats["stats"][key]) >= at_least  # type: ignore[index]

        self.wait_for(check, timeout, description, interval=0.5)

    # ------------------------------------------------------------------- UI
    def dump_xml(self, *, windows: bool = False) -> ET.Element:
        try:
            return self._dump_xml(windows=windows)
        except CaptureError:
            if windows:
                # Older uiautomator builds may not know --windows.
                return self._dump_xml(windows=False)
            raise

    def _dump_xml(self, *, windows: bool) -> ET.Element:
        last_err: Exception | None = None
        remote = "/sdcard/ui_dump.xml"
        cmd = ["uiautomator", "dump"]
        if windows:
            # Without --windows the dump contains only the focused app window;
            # the IME window (ime_pause_resume_button, ime_send_button) is
            # missing on API 37.
            cmd.append("--windows")
        cmd.append(remote)
        for _ in range(5):
            proc = self.run(
                self.adb + ["shell", *cmd],
                timeout=20,
                check=False,
                label="uiautomator dump",
            )
            if "dumped to" in (proc.stdout + proc.stderr) or proc.returncode == 0:
                raw = self.adb_exec_out(["cat", remote], timeout=15, label="cat ui dump")
                start = raw.find(b"<?xml")
                if start >= 0:
                    try:
                        return ET.fromstring(raw[start:].decode("utf-8", "replace"))
                    except ET.ParseError as exc:
                        last_err = exc
            time.sleep(0.4)
        raise CaptureError(f"uiautomator dump failed: {last_err}")

    @staticmethod
    def _bounds(node: ET.Element) -> tuple[int, int, int, int] | None:
        bounds = node.attrib.get("bounds", "")
        # "[x1,y1][x2,y2]"
        try:
            left, right = bounds.split("][")
            x1, y1 = (int(v) for v in left.strip("[").split(","))
            x2, y2 = (int(v) for v in right.strip("]").split(","))
            if x2 > x1 and y2 > y1:
                return x1, y1, x2, y2
        except Exception:
            pass
        return None

    def find_in_root(self, root: ET.Element, id_name: str | None = None, text: str | None = None, content_desc: str | None = None) -> ET.Element | None:
        for node in root.iter("node"):
            if id_name is not None and not node.attrib.get("resource-id", "").endswith(":id/" + id_name):
                continue
            if text is not None and node.attrib.get("text", "") != text:
                continue
            if content_desc is not None and node.attrib.get("content-desc", "") != content_desc:
                continue
            if self._bounds(node) is None:
                continue
            return node
        return None

    def find_node(self, id_name: str | None = None, text: str | None = None, content_desc: str | None = None) -> ET.Element | None:
        return self.find_in_root(self.dump_xml(), id_name=id_name, text=text, content_desc=content_desc)

    def wait_root(
        self,
        id_name: str | None = None,
        *,
        text: str | None = None,
        content_desc: str | None = None,
        timeout: float = 12.0,
        description: str | None = None,
    ) -> ET.Element:
        desc = description or id_name or text or content_desc or "node"
        predicate = lambda: self._root_if_present(
            id_name=id_name, text=text, content_desc=content_desc
        )
        try:
            return self.wait_for(predicate, timeout, desc, interval=0.5)
        except CaptureError:
            # A late SystemUI ANR dialog can hide the target for a moment.
            self.dismiss_anr()
            return self.wait_for(predicate, timeout, desc, interval=0.5)

    def _root_if_present(self, *, id_name: str | None, text: str | None, content_desc: str | None) -> ET.Element | None:
        root = self.dump_xml()
        if self.find_in_root(root, id_name=id_name, text=text, content_desc=content_desc) is not None:
            return root
        return None

    def wait_node(
        self,
        id_name: str | None = None,
        *,
        text: str | None = None,
        content_desc: str | None = None,
        timeout: float = 12.0,
        description: str | None = None,
    ) -> ET.Element:
        root = self.wait_root(id_name, text=text, content_desc=content_desc, timeout=timeout, description=description)
        node = self.find_in_root(root, id_name=id_name, text=text, content_desc=content_desc)
        if node is None:
            raise CaptureError(f"node disappeared: {id_name or text or content_desc}")
        return node

    def wait_node_gone(self, id_name: str, timeout: float = 12.0) -> None:
        def gone() -> bool:
            return self.find_node(id_name=id_name) is None

        self.wait_for(gone, timeout, f"{id_name} gone", interval=0.5)

    def tap_node(self, node: ET.Element) -> None:
        bounds = self._bounds(node)
        if bounds is None:
            raise CaptureError("node has no bounds")
        if not self.foreground_is(PACKAGE):
            self.dismiss_anr()
        x = (bounds[0] + bounds[2]) // 2
        y = (bounds[1] + bounds[3]) // 2
        self.shell(f"input tap {x} {y}")

    def tap_id(self, id_name: str, *, timeout: float = 12.0, settle: float = 0.5) -> None:
        node = self.wait_node(id_name, timeout=timeout)
        self.tap_node(node)
        if settle:
            time.sleep(settle)

    def tap_ime_button(self, id_name: str, *, timeout: float = 12.0) -> None:
        """Taps an IME-bar button by id, reading bounds from the all-windows dump."""
        def find() -> ET.Element | None:
            root = self.dump_xml(windows=True)
            return self.find_in_root(root, id_name=id_name)

        node = self.wait_for(find, timeout, id_name, interval=0.5)
        self.tap_node(node)

    def swipe_up(self) -> None:
        """Scrolls the foreground ScrollView down by roughly a third."""
        width, height = self.resolution
        x = width // 2
        y1 = int(height * 0.72)
        y2 = int(height * 0.38)
        self.shell(f"input swipe {x} {y1} {x} {y2} 300")
        time.sleep(0.5)

    def find_node_scrolled(self, id_name: str, *, max_swipes: int = 8) -> ET.Element | None:
        """Finds an id in the current dump, scrolling down when it is off-screen.

        uiautomator dump prunes off-screen ScrollView children; on short
        foldable viewports (4:3 landscape, 1:1) the lower Settings rows and
        provider fields sit below the fold.
        """
        node = self.find_node(id_name=id_name)
        if node is not None:
            return node
        for _ in range(max_swipes):
            self.swipe_up()
            node = self.find_node(id_name=id_name)
            if node is not None:
                return node
        return None

    def tap_id_scrolled(self, id_name: str, *, max_swipes: int = 8, settle: float = 0.5) -> None:
        node = self.find_node_scrolled(id_name, max_swipes=max_swipes)
        if node is None:
            raise CaptureError(f"node not found after scrolling: {id_name}")
        self.tap_node(node)
        if settle:
            time.sleep(settle)

    def current_focus(self) -> str:
        out = self.shell("dumpsys window", check=False)
        for line in out.splitlines():
            if "mCurrentFocus=" in line:
                return line.strip()
        return ""

    def foreground_is(self, package_or_activity: str) -> bool:
        return package_or_activity in self.current_focus()

    def wait_foreground(self, needle: str, timeout: float = 15.0) -> None:
        self.wait_for(lambda: self.foreground_is(needle), timeout, f"foreground {needle}", interval=0.5)

    def dismiss_anr(self) -> None:
        """Taps 'Wait' on a System UI ANR dialog if one is in front."""
        for _ in range(3):
            if self.foreground_is(PACKAGE):
                return
            try:
                root = self.dump_xml()
            except CaptureError:
                time.sleep(0.5)
                continue
            tapped = False
            for node in root.iter("node"):
                rid = node.attrib.get("resource-id", "")
                if rid in ("android:id/aerr_wait", "android:id/aerr_close"):
                    # Prefer Wait. Tap by coordinates directly: tap_node() calls
                    # dismiss_anr() when the app is not in front, which would
                    # recurse while this same dialog is still on screen.
                    if rid == "android:id/aerr_wait" or not tapped:
                        bounds = self._bounds(node)
                        if bounds is not None:
                            x = (bounds[0] + bounds[2]) // 2
                            y = (bounds[1] + bounds[3]) // 2
                            self.shell(f"input tap {x} {y}")
                        tapped = True
                        if rid == "android:id/aerr_wait":
                            break
            if tapped:
                time.sleep(1.0)
                continue
            return

    def hide_keyboard(self) -> None:
        if "mInputShown=true" in self.shell("dumpsys input_method", check=False):
            self.shell("input keyevent 4")
            time.sleep(0.5)

    def keyboard_shown(self) -> bool:
        return "mInputShown=true" in self.shell("dumpsys input_method", check=False)

    def wait_keyboard(self, shown: bool, timeout: float = 12.0) -> None:
        def check() -> bool:
            return self.keyboard_shown() is shown

        try:
            self.wait_for(check, timeout, f"keyboard shown={shown}", interval=0.4)
        except CaptureError:
            if self.foreground_is(PACKAGE):
                raise
            self.dismiss_anr()
            self.wait_for(check, timeout, f"keyboard shown={shown}", interval=0.4)

    def type_text(self, text: str, *, label: str = "text") -> None:
        """Types ASCII text with one adb call per word (+ SPACE keyevents)."""
        words = text.split(" ")
        for index, word in enumerate(words):
            if word:
                # shlex.quote keeps the remote shell from expanding URL punctuation.
                self.run(
                    self.adb + ["shell", "input text " + shlex.quote(word)],
                    timeout=20,
                    label=f"type {label}",
                )
            if index != len(words) - 1:
                self.shell("input keyevent 62", check=False)

    def fill_field(self, id_name: str, text: str, *, secret: bool = False, label: str | None = None) -> None:
        node = self.wait_node(id_name, timeout=12)
        self.tap_node(node)
        time.sleep(0.4)
        self.type_text(text, label=label or ("secret field" if secret else id_name))

    # --------------------------------------------------------------- actions
    def set_night(self, mode: str) -> None:
        want = "yes" if mode == "dark" else "no"
        self.shell(f"cmd uimode night {want}")
        self.wait_for(
            lambda: f"Night mode: {want}" in self.shell("cmd uimode night") or f"night mode: {want}" in self.shell("cmd uimode night").lower(),
            8,
            f"night mode {want}",
            interval=0.4,
        )
        time.sleep(0.8)

    def ensure_polished_ime(self) -> None:
        """Enables and selects the Polished voice IME, verifying mCurMethodId."""
        def current() -> str:
            out = self.shell("dumpsys input_method", check=False)
            for line in out.splitlines():
                # API 35 dumps `mCurMethodId=`, API 37 dumps `mCurImeId=`.
                for key in ("mCurMethodId=", "mCurImeId="):
                    if key in line:
                        return line.split(key, 1)[1].strip().split()[0]
            return ""

        for _ in range(20):
            self.shell(f"ime enable {IME_COMPONENT}", check=False)
            self.shell(f"ime set {IME_COMPONENT}", check=False)
            time.sleep(0.5)
            if current() == IME_COMPONENT:
                return
        raise CaptureError("could not select PolishedVoiceInputIME as the current IME")

    def reset_app(self) -> None:
        self.stop_audio_injector()
        self.shell(f"am force-stop {PACKAGE}", check=False)
        self.shell(f"pm clear {PACKAGE}", check=False)
        # External logs survive some pm clear paths; start every mode clean.
        self.shell(
            f"rm -rf /sdcard/Android/data/{PACKAGE}/files/logs",
            check=False,
        )
        self.shell(f"ime enable {IME_COMPONENT}", check=False)
        self.shell(f"ime set {IME_COMPONENT}", check=False)
        # Let the platform settle after pm clear.
        time.sleep(1.0)
        self._provider_configured = False

    def start_audio_injector(self) -> None:
        if self._injector is not None:
            return
        try:
            injector = AudioInjector(self.grpc_port, self.fixture_path)
            injector.start()
        except InjectorError as exc:
            raise EnvError(f"audio injection unavailable: {exc}") from exc
        self._injector = injector
        self.log(f"audio injection active (gRPC 127.0.0.1:{self.grpc_port}, real WAV fixture)")

    def stop_audio_injector(self) -> None:
        if self._injector is not None:
            self._injector.stop()
            self._injector = None

    def verify_live_audio(self, label: str) -> None:
        if self._injector is not None and self._injector.error:
            raise EnvError(f"audio injection failed: {self._injector.error}")
        raw = self.shell(
            f"cat /sdcard/Android/data/{PACKAGE}/files/logs/prepare.json 2>/dev/null",
            check=False,
        ).strip()
        peak = 0.0
        for line in raw.splitlines():
            line = line.strip()
            if not line:
                continue
            try:
                record = json.loads(line)
                peak = max(peak, float(record.get("max", 0.0)))
            except (TypeError, ValueError, json.JSONDecodeError):
                continue
        if peak <= 0.0:
            raise CaptureError(
                f"{label}: live fragment audio is silent (prepare.json peak={peak}); "
                "emulator microphone injection did not reach the app"
            )
        self.log(f"{label}: live fragment audio peak={peak:.0f}")

    def launch_workbench(self) -> None:
        self.shell(f"am force-stop {PACKAGE}", check=False)
        self.shell(f"am start -W -n {WORKBENCH}", timeout=30, label="start Workbench")
        self.dismiss_anr()
        self.wait_node("workbench_new", timeout=20)
        self.wait_foreground("WorkbenchActivity", timeout=10)

    def grant_mic(self, granted: bool) -> None:
        if granted:
            self.shell(f"pm grant {PACKAGE} android.permission.RECORD_AUDIO", check=False)
            self.shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS", check=False)
            self.wait_for(
                lambda: "android.permission.RECORD_AUDIO: granted=true" in self.shell(f"dumpsys package {PACKAGE}", check=False),
                6,
                "RECORD_AUDIO granted",
            )
        else:
            self.shell(f"pm revoke {PACKAGE} android.permission.RECORD_AUDIO", check=False)
        time.sleep(0.6)

    def clear_focused_field(self, expected_len: int) -> None:
        """Clears the focused EditText before retyping a value."""
        count = max(24, expected_len + 12)
        self.shell("input keyevent 123", check=False)  # MOVE_END
        self.shell("input keyevent " + " ".join(["67"] * count), check=False)

    def configure_providers(self) -> None:
        """Navigates Workbench -> Settings -> Providers and enters provider config."""
        stt_url = os.environ["SCREENSHOTS_STT_URL"]
        stt_token = os.environ["SCREENSHOTS_STT_TOKEN"]
        stt_model = os.environ["SCREENSHOTS_STT_MODEL"]
        llm_url = os.environ["SCREENSHOTS_LLM_URL"]
        llm_token = os.environ["SCREENSHOTS_LLM_TOKEN"]
        llm_model = os.environ["SCREENSHOTS_LLM_MODEL"]

        self.tap_id("workbench_settings")
        self.wait_root("category_providers", timeout=15)
        self.tap_id_scrolled("category_providers", settle=0.5)
        self.wait_root("stt_url", timeout=15)
        fields = [
            ("stt_url", stt_url, False),
            ("stt_token", stt_token, True),
            ("stt_model", stt_model, False),
            ("llm_url", llm_url, False),
            ("llm_token", llm_token, True),
            ("llm_model", llm_model, False),
        ]
        for field_id, value, secret in fields:
            ok = False
            for attempt in range(3):
                node = self.find_node_scrolled(field_id)
                if node is None:
                    root = self.wait_root(field_id, timeout=10)
                    node = self.find_in_root(root, field_id)
                if node is None:
                    raise CaptureError(f"provider field not found: {field_id}")
                self.tap_node(node)
                self.wait_keyboard(True, timeout=8)
                self.clear_focused_field(len(value))
                self.type_text(value, label=("secret field" if secret else field_id))
                time.sleep(0.2)
                root = self.dump_xml()
                node = self.find_in_root(root, field_id)
                actual = node.attrib.get("text", "") if node is not None else ""
                if secret:
                    ok = bool(actual) and actual != "API Token" and (
                        actual == value or len(actual) == len(value)
                    )
                else:
                    ok = actual == value
                if ok:
                    break
                self.log(
                    f"provider field {field_id} mismatch on attempt {attempt + 1}; retrying"
                )
            if not ok:
                raise CaptureError(f"could not set provider field {field_id} correctly")
            self.shell("input keyevent 4")
            self.wait_keyboard(False, timeout=8)
            time.sleep(0.25)
        # Back to Settings overview, then back out to apply the draft.
        self.shell("input keyevent 4")
        self.wait_root("category_providers", timeout=10)
        self.shell("input keyevent 4")
        self.wait_root("workbench_new", timeout=15)
        self._provider_configured = True
        # #333: let the "Settings saved" Android system toast (LENGTH_SHORT)
        # fade before the first capture.
        time.sleep(3.2)

    # ------------------------------------------------------------ toast gate
    # #333/#374: `Toasts.short` and the #88 long-press hint are Android system
    # toasts (the persistent `Toasts.show` bubbles are app-drawn views and do
    # NOT open a system toast window — they stay until OK and the screenshot
    # states do not raise one); a required state must never capture a visible
    # system toast. The gate polls `dumpsys window` for the system toast
    # window (`Window{… u0 Toast}`, `ty=TOAST`, window type 2005) and waits
    # until it is gone, failing the capture when it stays visible.
    # The all-windows accessibility dump does NOT expose the Android 12+ toast
    # node on API 35 (it only carries the status-bar clock), so the window
    # probe is the signal; where the System UI exposes no toast window the
    # self-probe sets the gate inactive and the conservative waits take over.
    def _toast_window_visible(self) -> bool:
        out = self.shell("dumpsys window windows", check=False)
        for line in out.splitlines():
            if "Window{" in line and re.search(r"\bToast\}", line):
                return True
            if re.search(r"\bty=TOAST\b", line) or re.search(r"\btype=2005\b", line):
                return True
        return False

    def toast_visible(self) -> bool:
        if not self.toast_gate_active:
            return False
        return self._toast_window_visible()

    def wait_toast_gone(self, timeout: float = 8.0, label: str = "system toast") -> None:
        """Polls until no system toast is visible; raises CaptureError on timeout."""
        if not self.toast_gate_active:
            return
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            if not self.toast_visible():
                return
            time.sleep(0.25)
        if self.toast_visible():
            raise CaptureError(f"{label}: still visible after {timeout:.1f}s")

    def assert_no_toast(self, state: str) -> None:
        if not self.toast_gate_active:
            return
        self.wait_toast_gone(timeout=8.0, label=f"{state}: system toast")

    def probe_toast_gate(self) -> None:
        """#333 self-probe: trigger a system toast, prove the gate sees it and
        turns green after it fades; fall back to the conservative waits when
        the System UI does not expose the toast at all."""
        try:
            self.launch_workbench()
            self.tap_id("workbench_settings", settle=0.7)
            self.wait_root("category_providers", timeout=12)
            # Leaving Settings saves the untouched draft and shows the
            # short "Settings saved" system toast.
            self.shell("input keyevent 4")
            seen = False
            deadline = time.monotonic() + 3.0
            while time.monotonic() < deadline:
                if self.toast_visible():
                    seen = True
                    break
                time.sleep(0.1)
            if not seen:
                self.toast_gate_active = False
                self.log(
                    "toast gate self-probe: System UI did not expose the toast "
                    "window — conservative waits are the fallback"
                )
                time.sleep(3.0)
                return
            self.log("toast gate self-probe: toast detected (positive probe)")
            self.wait_toast_gone(timeout=8.0, label="toast gate self-probe")
            self.log("toast gate self-probe: toast gone after waiting (negative probe green)")
        except CaptureError as exc:
            self.toast_gate_active = False
            self.log(
                f"toast gate self-probe error ({exc}) — conservative waits are the fallback"
            )
            time.sleep(3.0)

    # -------------------------------------------------------------- capture
    def capture(self, state: str, mode: str) -> None:
        if state in STATE_ORDER:
            self.assert_no_toast(state)
        self.dismiss_anr()
        self.wait_foreground(PACKAGE, timeout=10)
        time.sleep(0.35)
        args = ["screencap", "-p"]
        if self.display_id:
            args += ["-d", self.display_id]
        png = self.adb_exec_out(args, timeout=30, label="screencap")
        if len(png) < 24 or png[:8] != b"\x89PNG\r\n\x1a\n":
            raise CaptureError(f"{state}-{mode}: screencap did not return a PNG")
        width, height = struct.unpack(">II", png[16:24])
        if (width, height) != self.resolution:
            raise CaptureError(
                f"{state}-{mode}: wrong size {width}x{height}, "
                f"expected {self.resolution[0]}x{self.resolution[1]}"
            )
        target = self.out / f"{state}-{mode}.png"
        target.write_bytes(png)
        self.entries.append(
            {
                "state": state,
                "mode": mode,
                "file": target.name,
                "source": (
                    f"emulator {self.avd} (headless, "
                    f"{self.resolution[0]}x{self.resolution[1]}, adb screencap)"
                ),
            }
        )
        self.log(f"captured {target.name} ({len(png)} bytes)")

    # ------------------------------------------------------------- sequences
    def capture_workbench_states(self, mode: str) -> None:
        # Permission is denied here so opening Raw does not auto-record.
        self.grant_mic(False)
        self.launch_workbench()
        self.capture("workbench-empty", mode)

        # Seed one dictation by typing into the compose Raw field.
        self.tap_id("workbench_new", settle=0.5)
        self.wait_keyboard(True, timeout=8)
        root = self.wait_root("workbench_raw", timeout=10)
        self.tap_node(self.find_in_root(root, "workbench_raw"))
        time.sleep(0.4)
        self.type_text(SEED_RAW, label="seed dictation")
        time.sleep(0.9)  # let the 500 ms draft debounce settle
        self.hide_keyboard()
        self.tap_id("workbench_new", settle=0.8)  # materialise compose into the FIFO

        # Fresh entry rests on the compose slot; navigate to the stored page.
        self.launch_workbench()
        self.tap_id("workbench_prev", settle=0.7)
        self.capture("workbench-stored", mode)

        self.tap_id("raw_bar_toggle", settle=0.6)
        self.capture("workbench-raw-open", mode)

        # Polish via the configured LLM (two calls: polished text + headline).
        self.tap_id("raw_bar_polish", settle=0.6)
        self.wait_root("workbench_polished_preview", timeout=60, description="polished text result")
        # #333: the "Copied to clipboard" Android system toast (LENGTH_SHORT)
        # fades before the capture; the gate below double-checks.
        time.sleep(3.2)

        # Collapse Raw again, then open Polished through its preview tap.
        self.tap_id("raw_bar_toggle", settle=0.6)
        self.tap_id("workbench_polished_preview", settle=0.7)
        self.capture("workbench-polished-open", mode)

    def capture_ime_states(self, mode: str) -> None:
        self.grant_mic(True)
        self.mock_control(
            stt_delay_ms=0,
            llm_delay_ms=0,
            stt_status=200,
            llm_status=200,
        )
        self.mock_reset()
        self.launch_workbench()
        # force-stop can reset the default IME, so select Polished afterwards.
        self.ensure_polished_ime()
        stt_before = self.log_text("stt-response")
        self.tap_id("workbench_new", settle=0.6)
        self.wait_keyboard(True, timeout=8)
        # Feed the WAV fixture into the guest microphone once recording is live.
        self.start_audio_injector()
        try:
            # Wait for the first ~21 s slice to be transcribed.
            if self.real_stt:
                self.wait_log_change("stt-response", stt_before, 70, "live fragment STT response")
            else:
                self.wait_stat("stt_requests", 1, 55, "live fragment STT request")
            self.verify_live_audio("ime-recording")
            time.sleep(1.8)  # display tick after the fragment transcript arrives
            self.capture("ime-recording", mode)

            # Pause via the IME pause/resume button.
            log_before = len(self.ime_log())
            self.tap_ime_button("ime_pause_resume_button")
            self.wait_for(
                lambda: "state=PAUSED" in self.ime_log()[log_before:] or "pause cause=pause-button" in self.ime_log()[log_before:],
                8,
                "IME paused",
            )
            time.sleep(0.8)
            self.capture("ime-paused", mode)

            # Processing: delay the STT response so the stage line stays visible.
            if self.real_stt:
                self.tap_ime_button("ime_send_button")
                time.sleep(0.35)
                self.capture("ime-processing", mode)
            else:
                self.mock_control(stt_delay_ms=4000, llm_delay_ms=0)
                self.mock_reset()
                self.tap_ime_button("ime_send_button")
                self.wait_stat("stt_requests", 1, 12, "processing STT request")
                time.sleep(0.5)
                self.capture("ime-processing", mode)
                self.mock_control(stt_delay_ms=0)
        finally:
            self.stop_audio_injector()
        # Let the request finish and the keyboard hide after delivery.
        self.wait_keyboard(False, timeout=60)
        time.sleep(1.0)

        # Idle bar: deny the mic permission and open a fresh Raw field.
        self.grant_mic(False)
        self.launch_workbench()
        self.ensure_polished_ime()
        self.tap_id("workbench_new", settle=0.6)
        self.wait_keyboard(True, timeout=8)
        # #333: the microphone-unavailable system-toast chain (5.5 s target +
        # one re-show, visible until ~6.75 s) fades; 7.5 s is conservative.
        time.sleep(7.5)
        self.capture("ime-idle", mode)
        self.hide_keyboard()

    def ime_log(self) -> str:
        path = f"/sdcard/Android/data/{PACKAGE}/files/logs/ime-lifecycle.log"
        return self.shell(f"cat {path} 2>/dev/null", timeout=10, check=False)

    def log_text(self, base_name: str) -> str:
        path = f"/sdcard/Android/data/{PACKAGE}/files/logs/{base_name}.json"
        return self.shell(f"cat {path} 2>/dev/null", timeout=10, check=False)

    def wait_log_change(self, base_name: str, before: str, timeout: float, description: str) -> None:
        self.wait_for(
            lambda: self.log_text(base_name) not in ("", before),
            timeout,
            description,
            interval=0.5,
        )

    def capture_leftover(self, mode: str) -> None:
        self.grant_mic(True)
        # Mock STT: make the fragment request fail with 401 (AUTH) so the
        # journal keeps an unfinished leftover and auto-recovery skips it.
        # Real STT: let the fragment finish (DONE) and kill the process — the
        # all-DONE session is a completed leftover, also never auto-retried.
        self.mock_control(stt_delay_ms=0, llm_delay_ms=0, stt_status=(200 if self.real_stt else 401), llm_status=200)
        self.mock_reset()
        self.launch_workbench()
        self.ensure_polished_ime()
        stt_before = self.log_text("stt-response")
        self.tap_id("workbench_new", settle=0.6)
        self.wait_keyboard(True, timeout=8)
        self.start_audio_injector()
        try:
            if self.real_stt:
                self.wait_log_change("stt-response", stt_before, 70, "fragment STT response for leftover")
            else:
                self.wait_stat("stt_requests", 1, 55, "failing fragment STT request for leftover")
            time.sleep(1.0)  # journal record + failure class land
            self.shell(f"am force-stop {PACKAGE}", check=False)
        finally:
            self.stop_audio_injector()
        time.sleep(1.0)
        self.mock_control(stt_status=200)

        self.launch_workbench()
        # The leftover is the newest page; the compose slot's prev lands there.
        self.tap_id("workbench_prev", settle=0.8)
        # #375: an unfinished leftover carries the status block, not the buttons.
        self.wait_root("workbench_leftover_status", timeout=12)
        self.capture("workbench-leftover", mode)

    def capture_advanced_config(self, mode: str) -> None:
        """Captures Advanced scrolled to the Config export/import section (#324).

        The Config heading and hint carry no android:id, so config_import is
        the scroll anchor; one extra swipe_up() then reaches the page end so
        heading, both buttons and the hint are fully in frame.
        """
        node = self.find_node_scrolled("config_import", max_swipes=14)
        if node is None:
            raise CaptureError(
                "settings-advanced-config: anchor config_import not found after scrolling"
            )
        self.swipe_up()  # to the page end
        time.sleep(1.0)  # let the scroll settle before the capture
        if self.keyboard_shown():
            self.hide_keyboard()
        self.capture("settings-advanced-config", mode)

    def capture_settings_states(self, mode: str) -> None:
        self.launch_workbench()
        self.tap_id("workbench_settings", settle=0.7)
        self.wait_root("category_providers", timeout=12)
        self.capture("settings", mode)

        subs = [
            ("settings-providers", "category_providers"),
            ("settings-prompts", "category_prompts"),
            ("settings-output", "category_output"),
            ("settings-advanced", "category_advanced"),
        ]
        for state, button_id in subs:
            self.tap_id_scrolled(button_id, settle=0.8)
            self.capture(state, mode)
            if state == "settings-advanced":
                self.capture_advanced_config(mode)
            self.hide_keyboard()
            self.shell("input keyevent 4")
            time.sleep(0.6)

        # Help: Settings -> About -> Help (WebView).
        self.tap_id_scrolled("about_help", settle=0.6)
        self.wait_foreground("HelpActivity", timeout=12)
        time.sleep(2.2)
        self.capture("help", mode)

    def run_mode(self, mode: str) -> None:
        self.log(f"=== mode {mode} ===")
        self.set_night(mode)
        self.reset_app()
        self.launch_workbench()
        try:
            self.configure_providers()
        except CaptureError:
            self.log("provider setup interrupted; dismissing ANR and retrying once")
            self.dismiss_anr()
            self.launch_workbench()
            time.sleep(1.0)
            self.configure_providers()
        # Workbench + IME + leftover + Settings states in one flow.
        self.capture_workbench_states(mode)
        self.capture_ime_states(mode)
        self.capture_leftover(mode)
        self.capture_settings_states(mode)

    # ----------------------------------------------------------- finalising
    def verify_and_write_manifest(self, modes: list[str]) -> None:
        by_file = {entry["file"]: entry for entry in self.entries}
        missing: list[str] = []
        for state in STATE_ORDER:
            for mode in modes:
                name = f"{state}-{mode}.png"
                path = self.out / name
                if not path.is_file() or name not in by_file:
                    missing.append(name)
        if missing:
            raise CaptureError("missing captures: " + ", ".join(missing))
        if "light" in modes and "dark" in modes:
            for state in STATE_ORDER:
                light = (self.out / f"{state}-light.png").read_bytes()
                dark = (self.out / f"{state}-dark.png").read_bytes()
                if hashlib.sha256(light).digest() == hashlib.sha256(dark).digest():
                    raise CaptureError(f"{state}: light and dark screenshots are identical")
        # Order entries by STATE_ORDER then mode, if both modes present.
        order = {name: i for i, name in enumerate(STATE_ORDER)}
        entries = sorted(
            self.entries,
            key=lambda e: (order.get(e["state"], 999), modes.index(e["mode"]), e["file"]),
        )
        manifest = {
            "generated_by": "scripts/screenshots.sh",
            "avd": self.avd,
            "resolution": f"{self.resolution[0]}x{self.resolution[1]}",
            "fixture": self.fixture,
            "audio_injection": "emulator gRPC injectAudio (HDA card, tracked WAV fixture)",
            "provider_mode": self.provider_mode,
            "screenshots": entries,
        }
        (self.out / "manifest.json").write_text(
            json.dumps(manifest, indent=2, ensure_ascii=False) + "\n",
            encoding="utf-8",
        )
        self.log(f"manifest written: {len(entries)} entries")


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description="Drive the screenshot state machine on the emulator")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--log-dir", default="")
    parser.add_argument("--mock-url", default="")
    parser.add_argument("--fixture", default="")
    parser.add_argument("--fixture-path", default="")
    parser.add_argument("--grpc-port", type=int, default=8554)
    parser.add_argument("--avd", default="Medium_Phone_API_35")
    parser.add_argument("--modes", default="light,dark")
    parser.add_argument("--resolution", default="1080x2400")
    args = parser.parse_args(argv)

    modes = [m.strip() for m in args.modes.split(",") if m.strip()]
    if not modes or any(m not in ("light", "dark") for m in modes):
        print("screenshots_driver: --modes must be light,dark", file=sys.stderr)
        return 2
    match = re.fullmatch(r"(\d+)x(\d+)", args.resolution.strip())
    if not match:
        print("screenshots_driver: --resolution must be WxH (e.g. 1080x2400)", file=sys.stderr)
        return 2
    resolution = (int(match.group(1)), int(match.group(2)))
    if resolution[0] <= 0 or resolution[1] <= 0:
        print("screenshots_driver: --resolution must be positive", file=sys.stderr)
        return 2

    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    driver = Driver(
        args.serial,
        out,
        args.mock_url,
        args.fixture,
        args.avd,
        grpc_port=args.grpc_port,
        fixture_path=args.fixture_path,
        log_dir=Path(args.log_dir) if args.log_dir else None,
        resolution=resolution,
    )
    try:
        driver.preflight()
        driver.probe_toast_gate()
        for mode in modes:
            driver.run_mode(mode)
        driver.verify_and_write_manifest(modes)
    except EnvError as exc:
        print(f"screenshots_driver: environment: {exc}", file=sys.stderr)
        return 2
    except CaptureError as exc:
        print(f"screenshots_driver: {exc}", file=sys.stderr)
        return 1
    finally:
        driver.stop_audio_injector()
        driver._log_file.close()
    print(
        f"screenshots_driver: OK ({len(driver.entries)} captures in {out}, "
        f"logs in {driver.log_path.parent})"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
