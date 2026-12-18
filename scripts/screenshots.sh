#!/usr/bin/env bash
# Capture the public app screenshots on the API-35 emulator (light + dark).
#
# Starts (or reuses) a headless Medium_Phone_API_35 emulator, builds and
# installs the release APK, seeds deterministic neutral state through the
# app's own UI, feeds a tracked real WAV fixture into the emulator microphone
# via the emulator's gRPC injectAudio RPC, uses a local mock STT/LLM endpoint
# when no real provider keys are configured, and writes flat PNGs +
# manifest.json to --out.
#
# Default target is a fresh temp directory — docs/img/ is only written when
# --out explicitly points there.
#
# Exit codes: 0 = all states captured and verified, 1 = capture/verification
# failure, 2 = environment problem (adb/emulator/AVD/tooling/fixture).
#
# Usage:
#   scripts/screenshots.sh                                    # temp out dir
#   scripts/screenshots.sh --out /tmp/screens
#   scripts/screenshots.sh --out docs/img --fixture samples/screenshot/short_18s.wav
#
# Real provider keys (never logged, never committed; env or a gitignored .env
# file with the same names):
#   SCREENSHOTS_STT_URL, SCREENSHOTS_STT_TOKEN, SCREENSHOTS_STT_MODEL
#   SCREENSHOTS_LLM_URL, SCREENSHOTS_LLM_TOKEN, SCREENSHOTS_LLM_MODEL
# When STT (or LLM) keys are absent that side falls back to scripts/mock_stt_llm.py.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
PKG="com.georgernstgraf.polishedrecognition"
AVD="Medium_Phone_API_35"
OUT=""
LOG_DIR=""
SERIAL=""
SERIAL_ARG="${ANDROID_SERIAL:-}"
PORT="${SCREENSHOTS_PORT:-8765}"
GRPC_PORT="${SCREENSHOTS_GRPC_PORT:-8554}"
FIXTURE="$ROOT/samples/screenshot/short_O1itPiEfauQ.wav"
MODES="light,dark"

usage() {
    cat <<'EOF'
Capture public app screenshots on the headless API-35 emulator.

  --out DIR        output directory (default: fresh mktemp dir); flat
                   <name>-light.png / <name>-dark.png + manifest.json
  --log-dir DIR    log directory for emulator/mock/gradle/driver logs
                   (default: fresh mktemp dir outside --out)
  --serial SERIAL  adb serial of an emulator (default: ANDROID_SERIAL, else
                   reuse one running emulator or start a fresh one)
  --avd NAME       AVD to start (default: Medium_Phone_API_35)
  --fixture FILE   WAV audio fixture (default:
                   samples/screenshot/short_O1itPiEfauQ.wav; the 18 s excerpt
                   samples/screenshot/short_18s.wav is also tracked)
  --port PORT      host port for the local mock STT/LLM server (default: 8765)
  --grpc-port PORT host port for the emulator gRPC audio injector (default: 8554)
  -h, --help       this help

The emulator is started with `-feature -VirtioSndCard` (HDA sound card, whose
capture path works on API 35) and `-grpc PORT`; the fixture is streamed into
the guest microphone via EmulatorController.injectAudio (real WAV audio, no
host microphone required).

Real provider keys come from the environment or the gitignored .env file:
SCREENSHOTS_STT_URL / _TOKEN / _MODEL, SCREENSHOTS_LLM_URL / _TOKEN / _MODEL.
Missing sides fall back to the local mock endpoint (127.0.0.1:PORT via
`adb reverse`).

Exit codes: 0 ok, 1 capture/verification failure, 2 environment problem.
EOF
    exit 2
}

die() {
    echo "screenshots: $*" >&2
    exit 2
}

while [ $# -gt 0 ]; do
    case "$1" in
        --out) OUT="${2:?--out needs a path}"; shift 2 ;;
        --out=*) OUT="${1#*=}"; shift ;;
        --log-dir) LOG_DIR="${2:?--log-dir needs a path}"; shift 2 ;;
        --log-dir=*) LOG_DIR="${1#*=}"; shift ;;
        --serial) SERIAL_ARG="${2:?--serial needs a value}"; shift 2 ;;
        --serial=*) SERIAL_ARG="${1#*=}"; shift ;;
        --avd) AVD="${2:?--avd needs a name}"; shift 2 ;;
        --avd=*) AVD="${1#*=}"; shift ;;
        --fixture) FIXTURE="${2:?--fixture needs a path}"; shift 2 ;;
        --fixture=*) FIXTURE="${1#*=}"; shift ;;
        --port) PORT="${2:?--port needs a number}"; shift 2 ;;
        --port=*) PORT="${1#*=}"; shift ;;
        --grpc-port) GRPC_PORT="${2:?--grpc-port needs a number}"; shift 2 ;;
        --grpc-port=*) GRPC_PORT="${1#*=}"; shift ;;
        -h|--help) usage ;;
        *) die "unknown argument: $1 (try --help)" ;;
    esac
done

# --- tooling / inputs -------------------------------------------------------
command -v adb >/dev/null 2>&1 || die "adb not found in PATH"
command -v emulator >/dev/null 2>&1 || die "emulator not found in PATH"
command -v python3 >/dev/null 2>&1 || die "python3 not found in PATH"
[ -f "$FIXTURE" ] || die "fixture not found: $FIXTURE"
python3 - "$FIXTURE" <<'PY' || die "fixture is not a usable 16-bit PCM WAV: $FIXTURE"
import sys, wave
try:
    w = wave.open(sys.argv[1], "rb")
    nchannels, sampwidth, _, nframes = w.getnchannels(), w.getsampwidth(), w.getframerate(), w.getnframes()
    w.close()
except Exception:
    raise SystemExit(1)
if sampwidth != 2 or nchannels not in (1, 2) or nframes <= 0:
    raise SystemExit(1)
PY
fixture_abs="$(cd "$(dirname "$FIXTURE")" && pwd)/$(basename "$FIXTURE")"
# Manifest records a repo-relative path when possible (no absolute host paths).
case "$fixture_abs" in
    "$ROOT"/*) FIXTURE_DISPLAY="${fixture_abs#"$ROOT"/}" ;;
    *) FIXTURE_DISPLAY="$(basename "$FIXTURE")" ;;
esac

if [ -z "$OUT" ]; then
    OUT="$(mktemp -d "${TMPDIR:-/tmp}/polished-screenshots.XXXXXX")"
else
    mkdir -p "$OUT"
fi
OUT="$(cd "$OUT" && pwd)"
if [ -z "$LOG_DIR" ]; then
    LOG_DIR="$(mktemp -d "${TMPDIR:-/tmp}/polished-screenshots-logs.XXXXXX")"
else
    mkdir -p "$LOG_DIR"
fi
LOG_DIR="$(cd "$LOG_DIR" && pwd)"
echo "screenshots: artifacts in $OUT, logs in $LOG_DIR"

# Optional gitignored local config: only SCREENSHOTS_* keys are read, values
# are never echoed. Environment variables win over the file.
if [ -f "$ROOT/.env" ]; then
    while IFS='=' read -r key value; do
        case "$key" in
            SCREENSHOTS_STT_URL|SCREENSHOTS_STT_TOKEN|SCREENSHOTS_STT_MODEL|\
            SCREENSHOTS_LLM_URL|SCREENSHOTS_LLM_TOKEN|SCREENSHOTS_LLM_MODEL)
                if [ -z "${!key:-}" ]; then
                    value="${value%$'\r'}"
                    value="${value%\"}"; value="${value#\"}"
                    value="${value%\'}"; value="${value#\'}"
                    export "$key=$value"
                fi
                ;;
        esac
    done < <(grep -E '^[[:space:]]*SCREENSHOTS_[A-Z0-9_]+=' "$ROOT/.env" | sed 's/^[[:space:]]*//')
fi

STT_URL="${SCREENSHOTS_STT_URL:-}"
STT_TOKEN="${SCREENSHOTS_STT_TOKEN:-}"
STT_MODEL="${SCREENSHOTS_STT_MODEL:-whisper-large-v3}"
LLM_URL="${SCREENSHOTS_LLM_URL:-}"
LLM_TOKEN="${SCREENSHOTS_LLM_TOKEN:-}"
LLM_MODEL="${SCREENSHOTS_LLM_MODEL:-gpt-4o-mini}"
if { [ -n "$STT_URL" ] && [ -z "$STT_TOKEN" ]; } || { [ -z "$STT_URL" ] && [ -n "$STT_TOKEN" ]; }; then
    die "incomplete real STT config: set both SCREENSHOTS_STT_URL and SCREENSHOTS_STT_TOKEN"
fi
if { [ -n "$LLM_URL" ] && [ -z "$LLM_TOKEN" ]; } || { [ -z "$LLM_URL" ] && [ -n "$LLM_TOKEN" ]; }; then
    die "incomplete real LLM config: set both SCREENSHOTS_LLM_URL and SCREENSHOTS_LLM_TOKEN"
fi
USE_REAL_STT=0; [ -n "$STT_URL" ] && USE_REAL_STT=1
USE_REAL_LLM=0; [ -n "$LLM_URL" ] && USE_REAL_LLM=1
if [ "$USE_REAL_STT" = 1 ] && [ "$USE_REAL_LLM" = 1 ]; then
    PROVIDER_MODE="real"
elif [ "$USE_REAL_STT" = 1 ] || [ "$USE_REAL_LLM" = 1 ]; then
    PROVIDER_MODE="mixed"
else
    PROVIDER_MODE="mock"
fi

if ! emulator -list-avds 2>/dev/null | grep -Fxq "$AVD"; then
    die "AVD not found: $AVD (emulator -list-avds)"
fi

# --- cleanup trap -----------------------------------------------------------
EMU_STARTED=0
EMU_PID=""
MOCK_PID=""

cleanup() {
    local rc=$?
    if [ -n "$SERIAL" ]; then
        case "$SERIAL" in
            emulator-*) adb -s "$SERIAL" reverse --remove "tcp:$PORT" >/dev/null 2>&1 || true ;;
        esac
    fi
    if [ -n "$MOCK_PID" ]; then
        kill "$MOCK_PID" >/dev/null 2>&1 || true
        wait "$MOCK_PID" >/dev/null 2>&1 || true
    fi
    if [ "$EMU_STARTED" = 1 ]; then
        adb -s "$SERIAL" emu kill >/dev/null 2>&1 || true
        if [ -n "$EMU_PID" ]; then kill "$EMU_PID" >/dev/null 2>&1 || true; fi
        for _ in $(seq 1 20); do
            if ! adb devices | grep -q "^$SERIAL[[:space:]]"; then break; fi
            sleep 0.5
        done
        if [ -n "$EMU_PID" ]; then kill -9 "$EMU_PID" >/dev/null 2>&1 || true; fi
    fi
    exit "$rc"
}
trap cleanup EXIT

# --- emulator ---------------------------------------------------------------
adb start-server >/dev/null 2>&1 || die "could not start adb server"

device_state() {
    adb -s "$1" get-state 2>/dev/null | tr -d '\r' || true
}

wait_boot() {
    local serial="$1" timeout="${2:-240}" deadline
    deadline=$(( $(date +%s) + timeout ))
    while [ "$(date +%s)" -lt "$deadline" ]; do
        if [ "$(device_state "$serial")" = "device" ]; then
            local boot
            boot="$(adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
            if [ "$boot" = "1" ]; then
                sleep 2
                return 0
            fi
        fi
        sleep 2
    done
    return 1
}

start_emulator() {
    local port="$1"
    SERIAL="emulator-$port"
    # -feature -VirtioSndCard selects the HDA sound card: the virtio-snd
    # input card drops microphone PCM on headless API-35 (guest HAL keeps
    # inserting silence). -grpc exposes injectAudio so the real WAV fixture
    # reaches the app's AudioRecord without host audio hardware.
    emulator -avd "$AVD" -no-window -no-boot-anim -no-snapshot \
        -gpu swiftshader_indirect -port "$port" \
        -feature -VirtioSndCard -grpc "$GRPC_PORT" \
        > "$LOG_DIR/emulator.log" 2>&1 &
    EMU_PID=$!
    EMU_STARTED=1
    echo "screenshots: started emulator $SERIAL ($AVD, headless, HDA audio, gRPC $GRPC_PORT)"
}

if [ -n "$SERIAL_ARG" ]; then
    SERIAL="$SERIAL_ARG"
    case "$SERIAL" in
        emulator-*) ;;
        *) die "screenshots run on the emulator AVD only; serial '$SERIAL' is not an emulator" ;;
    esac
    if [ "$(device_state "$SERIAL")" != "device" ]; then
        port="${SERIAL#emulator-}"
        start_emulator "$port"
    fi
else
    mapfile -t EMULATORS < <(adb devices | awk -v s="emulator-" 'NR > 1 && $2 == "device" && index($1, s) == 1 { print $1 }')
    if [ "${#EMULATORS[@]}" -eq 1 ]; then
        SERIAL="${EMULATORS[0]}"
    elif [ "${#EMULATORS[@]}" -gt 1 ]; then
        die "more than one emulator attached (${EMULATORS[*]}) — pick one with --serial"
    else
        # Find a free console port (5554, 5556, ... up to 5584).
        port=""
        for candidate in $(seq 5554 2 5584); do
            if ! adb devices | grep -q "^emulator-$candidate[[:space:]]"; then
                port="$candidate"
                break
            fi
        done
        [ -n "$port" ] || die "no free emulator console port found"
        start_emulator "$port"
    fi
fi

wait_boot "$SERIAL" 240 || die "emulator $SERIAL did not finish booting (sys.boot_completed=1) within 240s; see $LOG_DIR/emulator.log"
echo "screenshots: device $SERIAL booted"

# --- mock STT/LLM fallback --------------------------------------------------
python3 "$HERE/mock_stt_llm.py" --host 127.0.0.1 --port "$PORT" \
    > "$LOG_DIR/mock.log" 2>&1 &
MOCK_PID=$!
mock_ready=0
for _ in $(seq 1 50); do
    if python3 - "$PORT" <<'PY' >/dev/null 2>&1
import sys, urllib.request
with urllib.request.urlopen("http://127.0.0.1:%s/__stats" % sys.argv[1], timeout=2) as r:
    r.read()
PY
    then mock_ready=1; break; fi
    if ! kill -0 "$MOCK_PID" >/dev/null 2>&1; then
        die "mock STT/LLM server exited early; see $LOG_DIR/mock.log"
    fi
    sleep 0.2
done
[ "$mock_ready" = 1 ] || die "mock STT/LLM server did not become ready on port $PORT"
if [ "$PROVIDER_MODE" = "mock" ]; then
    echo "screenshots: mock STT/LLM listening on 127.0.0.1:$PORT (emulator 127.0.0.1:$PORT via adb reverse)"
else
    echo "screenshots: provider mode $PROVIDER_MODE (real keys from local config, not logged) + mock control endpoint"
fi
if [ "$USE_REAL_STT" = 1 ]; then
    echo "screenshots: STT provider from local config (real keys, not logged)"
fi
MOCK_BASE_URL="http://127.0.0.1:$PORT"
# The app's targetSdk-37 local-network gate treats 10.0.2.2 as LAN; loopback
# via `adb reverse` is always exempt and reaches the host mock.
MOCK_EMU_URL="http://127.0.0.1:$PORT/v1/"
if adb -s "$SERIAL" reverse "tcp:$PORT" "tcp:$PORT" >/dev/null 2>&1; then
    echo "screenshots: adb reverse tcp:$PORT active (emulator 127.0.0.1:$PORT -> host mock)"
else
    echo "screenshots: warning: adb reverse failed; falling back to 10.0.2.2:$PORT" >&2
    MOCK_EMU_URL="http://10.0.2.2:$PORT/v1/"
fi

if [ "$USE_REAL_STT" = 1 ]; then
    export SCREENSHOTS_STT_URL="$STT_URL"
    export SCREENSHOTS_STT_TOKEN="$STT_TOKEN"
else
    export SCREENSHOTS_STT_URL="$MOCK_EMU_URL"
    export SCREENSHOTS_STT_TOKEN="mock-token"
fi
export SCREENSHOTS_STT_MODEL="$STT_MODEL"
if [ "$USE_REAL_LLM" = 1 ]; then
    export SCREENSHOTS_LLM_URL="$LLM_URL"
    export SCREENSHOTS_LLM_TOKEN="$LLM_TOKEN"
else
    export SCREENSHOTS_LLM_URL="$MOCK_EMU_URL"
    export SCREENSHOTS_LLM_TOKEN="mock-token"
fi
export SCREENSHOTS_LLM_MODEL="$LLM_MODEL"
export SCREENSHOTS_PROVIDER_MODE="$PROVIDER_MODE"
export SCREENSHOTS_STT_REAL="$USE_REAL_STT"
export SCREENSHOTS_LLM_REAL="$USE_REAL_LLM"

# --- release APK ------------------------------------------------------------
echo "screenshots: building and installing release APK on $SERIAL"
if ! ANDROID_SERIAL="$SERIAL" ./gradlew installRelease --console=plain > "$LOG_DIR/gradle-install.log" 2>&1; then
    echo "screenshots: gradle installRelease failed; see $LOG_DIR/gradle-install.log" >&2
    exit 1
fi
adb -s "$SERIAL" shell ime enable "$PKG/.service.PolishedVoiceInputIME" >/dev/null 2>&1 || true

# --- drive and capture ------------------------------------------------------
rc=0
python3 "$HERE/screenshots_driver.py" \
    --serial "$SERIAL" \
    --out "$OUT" \
    --log-dir "$LOG_DIR" \
    --mock-url "$MOCK_BASE_URL" \
    --fixture "$FIXTURE_DISPLAY" \
    --fixture-path "$fixture_abs" \
    --grpc-port "$GRPC_PORT" \
    --avd "$AVD" \
    --modes "$MODES" || rc=$?
if [ "$rc" != 0 ]; then
    exit "$rc"
fi

# --- independent verification ----------------------------------------------
python3 - "$OUT" <<'PY' || exit 1
import hashlib, json, struct, sys
from pathlib import Path
out = Path(sys.argv[1])
manifest_path = out / "manifest.json"
data = json.loads(manifest_path.read_text(encoding="utf-8"))
entries = data.get("screenshots", [])
if len(entries) < 28:
    raise SystemExit(f"manifest has only {len(entries)} entries")
files = set()
states = {}
for entry in entries:
    name = entry["file"]
    path = out / name
    if not path.is_file():
        raise SystemExit(f"missing {name}")
    png = path.read_bytes()
    if png[:8] != b"\x89PNG\r\n\x1a\n":
        raise SystemExit(f"{name}: not a PNG")
    w, h = struct.unpack(">II", png[16:24])
    if (w, h) != (1080, 2400):
        raise SystemExit(f"{name}: {w}x{h}, expected 1080x2400")
    files.add(name)
    states.setdefault(entry["state"], set()).add(entry["mode"])
for state, modes in states.items():
    if modes != {"light", "dark"}:
        raise SystemExit(f"state {state} has modes {sorted(modes)}")
for state in states:
    l = (out / f"{state}-light.png").read_bytes()
    d = (out / f"{state}-dark.png").read_bytes()
    if hashlib.sha256(l).digest() == hashlib.sha256(d).digest():
        raise SystemExit(f"{state}: light and dark are identical")
print(f"screenshots: verified {len(files)} PNGs (1080x2400), {len(states)} states, pairs differ")
PY

echo "screenshots: OK — artifacts in $OUT, logs in $LOG_DIR"
