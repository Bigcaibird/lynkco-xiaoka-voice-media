#!/usr/bin/env bash
set -euo pipefail

# Build com.cardesk.mediaprobe test APK (simulates Xiaoka IMediaCenterInternalApiSvc calls).
#
# Usage:
#   ANDROID_SDK_ROOT=/path/to/sdk bash probe/build-probe.sh <platform.pk8> <platform.x509.pem> [out.apk]

if [ $# -lt 2 ]; then
  echo "Usage: ANDROID_SDK_ROOT=/path/to/sdk $0 <platform.pk8> <platform.x509.pem> [out.apk]" >&2
  exit 1
fi

KEY="$1"
CERT="$2"
OUT_APK="${3:-mediaprobe.apk}"

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [ -z "$SDK" ]; then
  echo "ERROR: Set ANDROID_SDK_ROOT or ANDROID_HOME" >&2
  exit 1
fi

BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -n 1)"
AJ="$(ls "$SDK"/platforms/android-*/android.jar | sort -V | tail -n 1)"

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

mkdir -p "$WORK/classes" "$WORK/dex"
javac -source 1.8 -target 1.8 -cp "$AJ" -d "$WORK/classes" \
  "$SCRIPT_DIR/src/com/cardesk/mediaprobe/MainActivity.java"
"$BT/d8" --min-api 28 --lib "$AJ" --output "$WORK/dex" "$WORK/classes/com/cardesk/mediaprobe"/*.class
cp "$WORK/dex/classes.dex" "$WORK/classes.dex"
"$BT/aapt" package -f -M "$SCRIPT_DIR/AndroidManifest.xml" -I "$AJ" -F "$WORK/unsigned.apk"
(cd "$WORK" && "$BT/aapt" add -f "$WORK/unsigned.apk" classes.dex >/dev/null)
"$BT/zipalign" -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"
"$BT/apksigner" sign --key "$KEY" --cert "$CERT" --out "$OUT_APK" "$WORK/aligned.apk"
echo "DONE: $OUT_APK"
