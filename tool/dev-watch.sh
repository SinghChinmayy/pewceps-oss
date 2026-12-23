#!/usr/bin/env bash
# Live dev loop: rebuild the debug app and reinstall it on a phone whenever a source file changes.
# The app relaunches after each install, so the phone always shows the latest code.
# The debug build is package me.chinmaysingh.pewceps.dev, so it installs beside the release app.
#
#   tool/dev-watch.sh                 # one attached device; picks the phone if an emulator is also up
#   tool/dev-watch.sh --phone         # require a USB phone (never the emulator); fails if none
#   tool/dev-watch.sh <adb-serial>    # a specific device, phone or emulator
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
PKG="me.chinmaysingh.pewceps.dev"
APK="app/build/outputs/apk/debug/app-debug.apk"
# adb is often missing from PATH in non-login shells (T3 project scripts); fall back to the SDK copy.
ADB_BIN="$(command -v adb || echo "$HOME/Library/Android/sdk/platform-tools/adb")"
[[ -x "$ADB_BIN" ]] || { echo "[dev-watch] adb not found (install Android SDK platform-tools)" >&2; exit 1; }

PHONE_ONLY=0
SERIAL=""
for arg in "$@"; do
  case "$arg" in
    --phone) PHONE_ONLY=1 ;;
    -h|--help) sed -n '2,8p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*) echo "[dev-watch] unknown option: $arg" >&2; exit 2 ;;
    *) SERIAL="$arg" ;;
  esac
done

# Serials of every attached device that is ready (state "device").
ready_devices() { "$ADB_BIN" devices | awk 'NR>1 && $2=="device" {print $1}'; }

if [[ -z "$SERIAL" ]]; then
  phones="$(ready_devices | grep -v '^emulator-' || true)"
  phone_count="$(grep -c . <<<"$phones" || true)"
  if [[ "$phone_count" -eq 1 ]]; then
    SERIAL="$phones"
  elif [[ "$phone_count" -gt 1 ]]; then
    echo "[dev-watch] more than one phone attached. Pass a serial:" >&2
    echo "$phones" >&2
    exit 1
  elif [[ "$PHONE_ONLY" -eq 1 ]]; then
    echo "[dev-watch] no phone attached over USB (check the cable, unlock the phone, allow USB debugging)" >&2
    exit 1
  fi
fi

ADB=("$ADB_BIN"); [[ -n "$SERIAL" ]] && ADB=("$ADB_BIN" -s "$SERIAL")
if [[ "$PHONE_ONLY" -eq 1 && "$SERIAL" == emulator-* ]]; then
  echo "[dev-watch] --phone given but the chosen device is an emulator: $SERIAL" >&2
  exit 1
fi

snapshot() {
  find . \( -path ./build -o -path '*/build' -o -path ./.gradle -o -path ./.git -o -path ./keystore.properties \) -prune -o \
    \( -name '*.kt' -o -name '*.kts' -o -name '*.xml' -o -name '*.ttf' -o -name '*.png' -o -name '*.webp' -o -name '*.toml' \) -print0 \
    | xargs -0 stat -f '%m %N' 2>/dev/null | sort | shasum | cut -d' ' -f1
}

install_now() {
  echo "[dev-watch] $(date +%H:%M:%S) building…"
  # Drop the old APK first so a failed build never reinstalls stale code.
  rm -f "$APK"
  ./gradlew -q assembleDebug 2>&1 | grep -E "^e: |FAILED|What went wrong" -A2 | head -20
  if [[ ! -f "$APK" ]]; then echo "[dev-watch] build failed, waiting for next change"; return; fi
  if "${ADB[@]}" install -r -t "$APK" 2>&1 | grep -q "Success"; then
    "${ADB[@]}" shell am start -n "$PKG/me.chinmaysingh.pewceps.MainActivity" >/dev/null 2>&1
    echo "[dev-watch] $(date +%H:%M:%S) installed and launched on ${SERIAL:-the attached device}"
  else
    echo "[dev-watch] install failed (is the phone unlocked and the install approved?)"
  fi
}

echo "[dev-watch] watching sources on ${SERIAL:-the attached device}. Ctrl-C to stop."
install_now
last="$(snapshot)"
while true; do
  sleep 2
  now="$(snapshot)"
  if [[ "$now" != "$last" ]]; then
    last="$now"
    install_now
  fi
done
