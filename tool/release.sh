#!/usr/bin/env bash
# Build a signed release APK on this Mac and publish it as a GitHub Release.
# Usage: tool/release.sh vX.Y.Z[-suffix]   (a -suffix tag becomes a pre-release)
# No CI: everything runs locally. Never prints the signing password.
set -euo pipefail

REPO="SinghChinmayy/pewceps-oss"
EXPECTED_SHA256="56:AF:A4:E5:07:24:EE:21:71:4E:C1:1E:B0:F4:D7:86:BC:06:37:27:93:78:C5:2A:92:1A:2C:0D:E2:E0:54:A7"
KEY_DIRS=("${PEWCEPS_KEY_DIR:-$HOME/.config/pewceps/keys}")

die() { echo "release: $*" >&2; exit 1; }

[[ $# -eq 1 ]] || die "usage: tool/release.sh vX.Y.Z[-suffix]"
TAG="$1"
[[ "$TAG" =~ ^v[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?$ ]] || die "bad tag '$TAG' (want vX.Y.Z or vX.Y.Z-suffix)"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"

command -v gh >/dev/null || die "gh not installed"
gh auth status >/dev/null 2>&1 || die "gh not logged in"
[[ -x "$JAVA_HOME/bin/java" ]] || die "JDK not found at $JAVA_HOME"

# --- git checks ---
[[ "$(git rev-parse --abbrev-ref HEAD)" == "main" ]] || die "not on main"
[[ -z "$(git status --porcelain)" ]] || die "working tree not clean"
git fetch origin --tags --quiet
[[ "$(git rev-parse HEAD)" == "$(git rev-parse origin/main)" ]] || die "HEAD != origin/main (push or pull first)"
git rev-parse -q --verify "refs/tags/$TAG" >/dev/null && die "tag $TAG exists locally"
[[ -z "$(git ls-remote --tags origin "refs/tags/$TAG")" ]] || die "tag $TAG exists on origin"
gh release view "$TAG" -R "$REPO" >/dev/null 2>&1 && die "release $TAG already exists"

# --- signing key lookup ---
KEY_DIR=""
for d in "${KEY_DIRS[@]}"; do
  if [[ -f "$d/pewceps-release.jks" && -f "$d/key.properties" ]]; then KEY_DIR="$d"; break; fi
done
[[ -n "$KEY_DIR" ]] || die "no signing key found in: ${KEY_DIRS[*]}"
echo "release: using key from $KEY_DIR"

prop() { grep -E "^$1=" "$KEY_DIR/key.properties" | head -n1 | cut -d= -f2-; }
STORE_PASSWORD="$(prop storePassword)"
KEY_PASSWORD="$(prop keyPassword)"
KEY_ALIAS="$(prop keyAlias)"
[[ -n "$STORE_PASSWORD" && -n "$KEY_PASSWORD" && -n "$KEY_ALIAS" ]] || die "key.properties incomplete"

[[ ! -e keystore.properties ]] || die "keystore.properties already exists; move it away first"
cleanup() { rm -f "$ROOT/keystore.properties"; }
trap cleanup EXIT
umask 077
printf 'storeFile=%s\nstorePassword=%s\nkeyAlias=%s\nkeyPassword=%s\n' \
  "$KEY_DIR/pewceps-release.jks" "$STORE_PASSWORD" "$KEY_ALIAS" "$KEY_PASSWORD" > keystore.properties

# --- build ---
./gradlew clean assembleRelease
APK_SRC="app/build/outputs/apk/release/app-release.apk"
[[ -f "$APK_SRC" ]] || die "APK not found at $APK_SRC"

# --- verify signer ---
BT_DIR="$ANDROID_HOME/build-tools"
BT_VER="$(ls "$BT_DIR" | sort -V | tail -n1)"
APKSIGNER="$BT_DIR/$BT_VER/apksigner"
[[ -x "$APKSIGNER" ]] || die "apksigner not found in $BT_DIR"
CERT_LINE="$("$APKSIGNER" verify --print-certs "$APK_SRC" | grep -m1 'certificate SHA-256 digest')" || die "apksigner verify failed"
norm() { tr -d ':' | tr '[:upper:]' '[:lower:]' | tr -d '[:space:]'; }
ACTUAL="$(printf '%s' "${CERT_LINE##*: }" | norm)"
WANT="$(printf '%s' "$EXPECTED_SHA256" | norm)"
[[ "$ACTUAL" == "$WANT" ]] || die "signer SHA-256 mismatch (got $ACTUAL); aborting, nothing published"
echo "release: signer SHA-256 ok"

mkdir -p build
APK="build/pewceps-$TAG.apk"
cp "$APK_SRC" "$APK"

# --- publish (gh creates the tag at origin/main) ---
FLAGS=()
[[ "$TAG" == *-* ]] && FLAGS+=(--prerelease)
COMMIT="$(git rev-parse --short HEAD)"
COUNT="$(git rev-list --count HEAD)"
gh release create "$TAG" "$APK" -R "$REPO" --target main --title "$TAG" \
  --notes "Pewceps $TAG (versionCode $COUNT, commit $COMMIT). Signed on the Mac." ${FLAGS[@]+"${FLAGS[@]}"}
git fetch origin --tags --quiet
echo "release: published $TAG -> $APK"
