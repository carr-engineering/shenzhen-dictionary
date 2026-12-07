#!/bin/sh
# Runs ML Kit and the own recogniser on a directory of images on the connected device or emulator.
#
#   tools/run_device.sh <image dir> <result dir> [max images]
#
# Pushes the images (a deterministic sample when [max images] is given), runs BaselineRun and copies
# the per-image JSON results into <result dir>.
set -eu
IMAGES="$1"; OUT="$2"; MAX="${3:-0}"
HERE="$(cd "$(dirname "$0")" && pwd)"
ADB="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
DEV=/data/local/tmp/ocr-eval
"$ADB" shell "rm -rf $DEV; mkdir -p $DEV"
LIST="$(mktemp)"
# Every n-th file of the sorted listing: stable across runs.
ls "$IMAGES" | grep -i -E '\.(jpg|jpeg|png|webp)$' | sort | awk -v max="$MAX" '{ a[NR] = $0 } END { step = (max > 0 && NR > max) ? NR / max : 1; for (i = 1; i <= NR && (max == 0 || n < max); i += step) { print a[int(i)]; n++ } }' > "$LIST"
echo "$(wc -l < "$LIST" | tr -d ' ') images"
while read -r name; do "$ADB" push "$IMAGES/$name" "$DEV/$name" > /dev/null; done < "$LIST"
rm -f "$LIST"
(cd "$HERE/../.." && ./gradlew :ocr-baseline:connectedDebugAndroidTest -q)
mkdir -p "$OUT"
cp "$HERE"/../build/outputs/connected_android_test_additional_output/debugAndroidTest/connected/*/ocr-eval/*.json "$OUT"/
echo "results in $OUT"
