#!/usr/bin/env bash
set -euo pipefail

# Build patched ecarx.xsf.mediacenter (v1f) from OEM base APK.
#
# Usage:
#   bash mediacenter-patch/build-patch.sh <base_mediacenter.apk> <platform.pk8> <platform.x509.pem> [out.apk]
#
# Requirements: apktool, zipalign, apksigner (Android build-tools on PATH or ANDROID_SDK_ROOT).

if [ $# -lt 3 ]; then
  echo "Usage: $0 <base_mediacenter.apk> <platform.pk8> <platform.x509.pem> [out.apk]" >&2
  exit 1
fi

BASE_APK="$1"
KEY="$2"
CERT="$3"
OUT_APK="${4:-mediacenter_v1f.apk}"

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PATCH_FILE="$SCRIPT_DIR/patches/VRControlMusicManager-v1f.patch"

find_tool() {
  local name="$1"
  if command -v "$name" >/dev/null 2>&1; then
    command -v "$name"
    return
  fi
  if [ -n "${ANDROID_SDK_ROOT:-}" ]; then
    local found
    found="$(ls -d "$ANDROID_SDK_ROOT"/build-tools/*/"$name" 2>/dev/null | sort -V | tail -n 1 || true)"
    if [ -n "$found" ]; then
      echo "$found"
      return
    fi
  fi
  echo "ERROR: $name not found on PATH or ANDROID_SDK_ROOT/build-tools" >&2
  exit 1
}

APKTOOL="$(command -v apktool)"
ZIPALIGN="$(find_tool zipalign)"
APKSIGNER="$(find_tool apksigner)"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

echo "==> [1/4] Decoding base APK..."
"$APKTOOL" d -f "$BASE_APK" -o "$WORK/dec" >/dev/null

echo "==> [2/4] Applying VRControlMusicManager v1f patch & bumping versionCode..."
patch -d "$WORK/dec" -p1 < "$PATCH_FILE"
python3 - "$WORK/dec/apktool.yml" <<'PY'
import re, sys
p = sys.argv[1]
txt = open(p, encoding="utf-8").read()
def bump(m):
    return f"{m.group(1)}{int(m.group(2)) + 1}{m.group(3)}"
txt2, n = re.subn(r"(versionCode:\s*['\"]?)(\d+)(['\"]?)", bump, txt, count=1)
assert n == 1, "versionCode not found in apktool.yml"
open(p, "w", encoding="utf-8").write(txt2)
PY

echo "==> [3/4] Rebuilding with apktool..."
"$APKTOOL" b "$WORK/dec" -o "$WORK/unsigned.apk" >/dev/null

echo "==> [4/4] Zipaligning & signing..."
"$ZIPALIGN" -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"
"$APKSIGNER" sign --key "$KEY" --cert "$CERT" --out "$OUT_APK" "$WORK/aligned.apk"
echo "DONE: $OUT_APK"
