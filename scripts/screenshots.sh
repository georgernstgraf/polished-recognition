#!/usr/bin/env bash
# Capture the public app screenshots on an API emulator (light + dark, or the
# dark-only foldable store set).
#
# Starts (or reuses) a headless emulator, builds and installs the release APK,
# seeds deterministic neutral state through the app's own UI, feeds a tracked
# real WAV fixture into the emulator microphone via the emulator's gRPC
# injectAudio RPC, uses a local mock STT/LLM endpoint when no real provider
# keys are configured, and writes flat PNGs (+ manifest.json for the phone
# profile) to --out.
#
# Profiles:
#   --profile phone    (default) Medium_Phone_API_35, 1080x2400, light + dark,
#                      15 states (14 + help), manifest.json in --out.
#   --profile foldable AVD Foldable_API_37 (Pixel Fold, auto-created when
#                      missing), three dark-only captures at the Play foldable
#                      slot sizes: 1:1 1840x1840, 4:3 landscape 2208x1656 and
#                      10:16 folded portrait 1080x1728. Each target runs the
#                      full dark state set into its own temp dir (kept, path
#                      printed) and copies the chosen state into --out under
#                      its store name. Never writes to docs/img/.
#
# Default target is a fresh temp directory — docs/img/ (phone) and
# fastlane/metadata/android/en-US/images/foldableScreenshots/ (foldable) are
# only written when --out explicitly points there.
#
# Exit codes: 0 = all states captured and verified, 1 = capture/verification
# failure, 2 = environment problem (adb/emulator/AVD/tooling/fixture).
#
# Usage:
#   scripts/screenshots.sh                                    # temp out dir
#   scripts/screenshots.sh --out /tmp/screens
#   scripts/screenshots.sh --out docs/img --fixture samples/screenshot/short_18s.wav
#   scripts/screenshots.sh --profile foldable \
#       --out fastlane/metadata/android/en-US/images/foldableScreenshots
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
PROFILE="phone"
AVD=""
AVD_EXPLICIT=0
OUT=""
LOG_DIR=""
SERIAL=""
SERIAL_ARG="${ANDROID_SERIAL:-}"
PORT="${SCREENSHOTS_PORT:-8765}"
GRPC_PORT="${SCREENSHOTS_GRPC_PORT:-8554}"
FIXTURE="$ROOT/samples/screenshot/short_O1itPiEfauQ.wav"
MODES="light,dark"
FOLDABLE_IMAGE="system-images;android-37.0;google_apis;x86_64"

usage() {
    cat <<'EOF'
Capture public app screenshots on the headless emulator.

  --profile PROFILE phone (default) or foldable (see below)
  --out DIR        output directory (default: fresh mktemp dir).
                   phone: flat <name>-light.png / <name>-dark.png +
                   manifest.json. foldable: exactly the three store PNGs
                   1-foldable-1x1-ime-recording.png (1840x1840),
                   2-foldable-4x3-workbench.png (2208x1656),
                   3-foldable-10x16-settings.png (1080x1728); no logs/manifest.
  --log-dir DIR    log directory for emulator/mock/gradle/driver logs
                   (default: fresh mktemp dir outside --out)
  --serial SERIAL  adb serial of an emulator (default: ANDROID_SERIAL, else
                   reuse one running emulator or start a fresh one)
  --avd NAME       AVD to start (default: phone Medium_Phone_API_35,
                   foldable Foldable_API_37)
  --fixture FILE   WAV audio fixture (default:
                   samples/screenshot/short_O1itPiEfauQ.wav; the 18 s excerpt
                   samples/screenshot/short_18s.wav is also tracked)
  --port PORT      host port for the local mock STT/LLM server (default: 8765)
  --grpc-port PORT host port for the emulator gRPC audio injector (default: 8554)
  -h, --help       this help

Profiles:
  phone     API-35 Medium_Phone_API_35, 1080x2400, light + dark, 15 states.
  foldable  AVD Foldable_API_37 (Pixel Fold; created via avdmanager when the
            default AVD is missing) and the three Play foldable slots:
              1x1   unfolded, wm size 1840x1840  -> 1840x1840  ime-recording
              4x3   unfolded, wm size 2208x1656  -> 2208x1656  workbench-polished-open
              10x16 folded,   wm size 1080x1728  -> 1080x1728  settings
            Posture switches via `adb emu fold` / `adb emu unfold` (emulator
            >= 37.3.10). Each target runs the driver dark-only into its own
            temp dir (kept after the run; paths printed at the end so the
            chosen motif can be swapped without a new capture run) and copies
            the chosen dark state to --out under the store name. Never writes
            to docs/img/.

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
        --profile) PROFILE="${2:?--profile needs phone or foldable}"; shift 2 ;;
        --profile=*) PROFILE="${1#*=}"; shift ;;
        --out) OUT="${2:?--out needs a path}"; shift 2 ;;
        --out=*) OUT="${1#*=}"; shift ;;
        --log-dir) LOG_DIR="${2:?--log-dir needs a path}"; shift 2 ;;
        --log-dir=*) LOG_DIR="${1#*=}"; shift ;;
        --serial) SERIAL_ARG="${2:?--serial needs a value}"; shift 2 ;;
        --serial=*) SERIAL_ARG="${1#*=}"; shift ;;
        --avd) AVD="${2:?--avd needs a name}"; AVD_EXPLICIT=1; shift 2 ;;
        --avd=*) AVD="${1#*=}"; AVD_EXPLICIT=1; shift ;;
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

case "$PROFILE" in
    phone) [ -n "$AVD" ] || AVD="Medium_Phone_API_35" ;;
    foldable) [ -n "$AVD" ] || AVD="Foldable_API_37" ;;
    *) die "unknown profile: $PROFILE (expected phone or foldable)" ;;
esac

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
    if [ "$PROFILE" = foldable ] && [ "$AVD" = "Foldable_API_37" ] && [ "$AVD_EXPLICIT" = 0 ]; then
        # Auto-create only the default foldable AVD; an explicit --avd typo
        # still fails fast below.
        emulator_real="$(readlink -f "$(command -v emulator)")"
        SDK_ROOT="$(cd "$(dirname "$emulator_real")/.." && pwd)"
        if [ ! -d "$SDK_ROOT/system-images/android-37.0/google_apis/x86_64" ]; then
            die "system image $FOLDABLE_IMAGE not installed under $SDK_ROOT; install it with: sdkmanager \"$FOLDABLE_IMAGE\""
        fi
        if [ -x "$SDK_ROOT/cmdline-tools/latest/bin/avdmanager" ]; then
            AVDMANAGER="$SDK_ROOT/cmdline-tools/latest/bin/avdmanager"
        elif command -v avdmanager >/dev/null 2>&1; then
            AVDMANAGER="$(command -v avdmanager)"
        else
            die "avdmanager not found in PATH (needed to create AVD $AVD)"
        fi
        echo "screenshots: creating AVD $AVD (pixel_fold, $FOLDABLE_IMAGE)"
        printf 'no\n' | "$AVDMANAGER" create avd --name "$AVD" --package "$FOLDABLE_IMAGE" --device pixel_fold >/dev/null \
            || die "could not create AVD $AVD with avdmanager ($FOLDABLE_IMAGE, device pixel_fold)"
        if ! emulator -list-avds 2>/dev/null | grep -Fxq "$AVD"; then
            die "AVD $AVD still missing after avdmanager create"
        fi
    else
        die "AVD not found: $AVD (emulator -list-avds)"
    fi
fi

# --- cleanup trap -----------------------------------------------------------
EMU_STARTED=0
EMU_PID=""
MOCK_PID=""

cleanup() {
    local rc=$?
    if [ -n "$SERIAL" ]; then
        case "$SERIAL" in
            emulator-*)
                if [ "$PROFILE" = foldable ]; then
                    # Leave the emulator un-overridden and unfolded for reuse.
                    adb -s "$SERIAL" shell wm size reset >/dev/null 2>&1 || true
                    adb -s "$SERIAL" shell wm density reset >/dev/null 2>&1 || true
                    adb -s "$SERIAL" emu unfold >/dev/null 2>&1 || true
                    sleep 1
                    adb -s "$SERIAL" shell wm size reset >/dev/null 2>&1 || true
                    sleep 1
                fi
                adb -s "$SERIAL" reverse --remove "tcp:$PORT" >/dev/null 2>&1 || true
                ;;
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
if [ "$PROFILE" = phone ]; then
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

    # --- independent verification ------------------------------------------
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
else
    # --- foldable profile: three dark-only targets --------------------------
    # tag | posture | wm size | chosen state | store file name
    FOLD_TARGETS=(
        "1x1|unfold|1840x1840|ime-recording|1-foldable-1x1-ime-recording.png"
        "4x3|unfold|2208x1656|workbench-polished-open|2-foldable-4x3-workbench.png"
        "10x16|fold|1080x1728|settings|3-foldable-10x16-settings.png"
    )
    TARGET_DIRS=()

    wait_physical_size() {
        local want="$1" timeout="${2:-30}" deadline
        deadline=$(( $(date +%s) + timeout ))
        while [ "$(date +%s)" -lt "$deadline" ]; do
            if adb -s "$SERIAL" shell wm size 2>/dev/null | tr -d '\r' | grep -q "^Physical size: $want$"; then
                return 0
            fi
            sleep 1
        done
        return 1
    }

    set_posture() {
        local posture="$1"
        if [ "$posture" = fold ]; then
            # Keep the folded outer display awake (Play capture recipe).
            adb -s "$SERIAL" shell settings put system fold_lock_behavior_setting stay_awake_on_fold_key >/dev/null 2>&1 || true
            adb -s "$SERIAL" emu fold >/dev/null || die "adb emu fold failed on $SERIAL"
            wait_physical_size 1080x2092 30 || die "folded display size 1080x2092 did not appear (wm size: $(adb -s "$SERIAL" shell wm size | tr '\n' ' '))"
            adb -s "$SERIAL" shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
            adb -s "$SERIAL" shell wm dismiss-keyguard >/dev/null 2>&1 || true
        else
            adb -s "$SERIAL" emu unfold >/dev/null || die "adb emu unfold failed on $SERIAL"
            wait_physical_size 2208x1840 30 || die "unfolded display size 2208x1840 did not appear (wm size: $(adb -s "$SERIAL" shell wm size | tr '\n' ' '))"
        fi
        sleep 1
    }

    for target in "${FOLD_TARGETS[@]}"; do
        IFS='|' read -r tag posture size state store_name <<< "$target"
        echo "screenshots: foldable target $tag ($posture, wm size $size, state $state)"
        set_posture "$posture"
        # Overrides are per physical display: reset the active display first.
        adb -s "$SERIAL" shell wm size reset >/dev/null
        adb -s "$SERIAL" shell wm density reset >/dev/null
        sleep 1
        if [ "$size" != "2208x1840" ] && [ "$size" != "1080x2092" ]; then
            adb -s "$SERIAL" shell wm size "$size" >/dev/null
        fi
        wm_now="$(adb -s "$SERIAL" shell wm size | tr -d '\r')"
        if ! printf '%s\n' "$wm_now" | grep -Fq "$size"; then
            die "wm size $size did not apply: $wm_now"
        fi
        adb -s "$SERIAL" shell cmd uimode night yes >/dev/null 2>&1 || true
        sleep 3

        target_dir="$(mktemp -d "${TMPDIR:-/tmp}/foldable-shots-${tag}.XXXXXX")"
        TARGET_DIRS+=("$tag=$target_dir")
        echo "screenshots: [$tag] full dark capture into $target_dir"
        rc=0
        python3 "$HERE/screenshots_driver.py" \
            --serial "$SERIAL" \
            --out "$target_dir" \
            --log-dir "$LOG_DIR" \
            --mock-url "$MOCK_BASE_URL" \
            --fixture "$FIXTURE_DISPLAY" \
            --fixture-path "$fixture_abs" \
            --grpc-port "$GRPC_PORT" \
            --avd "$AVD" \
            --modes dark \
            --resolution "$size" || rc=$?
        if [ "$rc" != 0 ]; then
            echo "screenshots: [$tag] driver failed (exit $rc); full capture in $target_dir" >&2
            exit "$rc"
        fi
        if [ ! -f "$target_dir/$state-dark.png" ]; then
            echo "screenshots: [$tag] chosen state $state-dark.png missing in $target_dir" >&2
            exit 1
        fi
        cp "$target_dir/$state-dark.png" "$OUT/$store_name"
    done

    # --- independent verification (exactly the three store PNGs) ------------
    python3 - "$OUT" <<'PY' || exit 1
import hashlib, struct, sys
from pathlib import Path
out = Path(sys.argv[1])
expected = {
    "1-foldable-1x1-ime-recording.png": (1840, 1840, "1:1"),
    "2-foldable-4x3-workbench.png": (2208, 1656, "4:3"),
    "3-foldable-10x16-settings.png": (1080, 1728, "10:16"),
}
found = sorted(p.name for p in out.iterdir())
if found != sorted(expected):
    raise SystemExit(f"expected exactly {sorted(expected)} in {out}, found {found}")
hashes = set()
for name, (want_w, want_h, label) in expected.items():
    data = (out / name).read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise SystemExit(f"{name}: not a PNG")
    w, h = struct.unpack(">II", data[16:24])
    if (w, h) != (want_w, want_h):
        raise SystemExit(f"{name}: {w}x{h}, expected {want_w}x{want_h}")
    if label == "1:1":
        if w != h or not (320 <= w <= 3840):
            raise SystemExit(f"{name}: not a valid 1:1 foldable shot ({w}x{h})")
    elif label == "4:3":
        if w * 3 != h * 4 or w < 427:
            raise SystemExit(f"{name}: not a valid 4:3 landscape foldable shot ({w}x{h})")
    else:
        if w * 16 != h * 10 or w > 2400:
            raise SystemExit(f"{name}: not a valid 10:16 folded shot ({w}x{h})")
    hashes.add(hashlib.sha256(data).hexdigest())
if len(hashes) != 3:
    raise SystemExit("the three foldable store PNGs are not distinct")
print("screenshots: verified 3 foldable PNGs (1840x1840, 2208x1656, 1080x1728), distinct")
PY

    echo "screenshots: full dark captures per target (kept for motif swaps):"
    for entry in "${TARGET_DIRS[@]}"; do
        echo "  ${entry%%=*}: ${entry#*=}"
    done
fi

echo "screenshots: OK — artifacts in $OUT, logs in $LOG_DIR"
