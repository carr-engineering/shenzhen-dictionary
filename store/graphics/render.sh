#!/usr/bin/env bash
# Renders every store image to out/<locale>/<form>/NN.png and out/<locale>/feature.png.
# Usage: ./render.sh [locale ...]        (default: en-US)
set -euo pipefail
cd "$(dirname "$0")"

CHROME="${CHROME:-/Applications/Google Chrome.app/Contents/MacOS/Google Chrome}"
SLIDES=8

# The App Store frames come from the iOS Simulator's artwork on this Mac (Xcode); draw them once.
[ -f frames/frames.js ] || xcrun swift tools/frames.swift frames

shot() { # width height output query
  "$CHROME" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=1 \
    --allow-file-access-from-files --virtual-time-budget=3000 \
    --window-size="$1,$2" --screenshot="$3" "file://$PWD/template.html?$4" >/dev/null 2>&1
}

for locale in "${@:-en-US}"; do
  for form in phone:1080:1920 tablet7:1080:1920 tablet10:2560:1440 desktop:2560:1440; do
    IFS=: read -r name w h <<<"$form"
    mkdir -p "out/$locale/$name"
    for i in $(seq 1 "$SLIDES"); do
      shot "$w" "$h" "$PWD/out/$locale/$name/$(printf '%02d' "$i").png" "locale=$locale&form=$name&slide=$i"
    done
  done
  mkdir -p "out/$locale/foldable"
  i=0
  for size in 2160:2160 2560:1920 1080:1728 2560:1920 1080:1728 2560:1920 1080:1728 2560:1920; do
    i=$((i + 1))
    shot "${size%:*}" "${size#*:}" "$PWD/out/$locale/foldable/$(printf '%02d' "$i").png" "locale=$locale&form=foldable&slide=$i"
  done
  # App Store: iPhone 6.3", iPad 13", iPhone Duo outer and inner displays.
  for form in iphone:1206:2622 ipad13:2064:2752 duo-outer:2034:1398 duo-inner:2007:2853; do
    IFS=: read -r name w h <<<"$form"
    mkdir -p "out/$locale/$name"
    for i in $(seq 1 "$SLIDES"); do
      shot "$w" "$h" "$PWD/out/$locale/$name/$(printf '%02d' "$i").png" "locale=$locale&form=$name&slide=$i"
    done
  done
  shot 1024 500 "$PWD/out/$locale/feature.png" "locale=$locale&form=feature"
  echo "rendered out/$locale"
done
