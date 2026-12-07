#!/usr/bin/env bash
# Renders the App Store creative assets (art.html) to out/<locale>/appstore-art/<variant>.png,
# plus <variant>-safe.png with Apple's art safe area outlined, for choosing.
# Usage: ./render-art.sh [variant ...]        (default: all)
set -euo pipefail
cd "$(dirname "$0")"

CHROME="${CHROME:-/Applications/Google Chrome.app/Contents/MacOS/Google Chrome}"
[ -f frames/frames.js ] || xcrun swift tools/frames.swift frames

ALL="header-a header-b header-c header-d search-a search-b search-c search-d universal-a universal-b"
OUT="out/en-US/appstore-art"
mkdir -p "$OUT"

size() {
  case "$1" in
    header-*) echo 3840,1646 ;;
    search-*) echo 3840,2560 ;;
    universal-*) echo 5244,2950 ;;
  esac
}

for v in ${@:-$ALL}; do
  for safe in 0 1; do
    suffix=""; [ "$safe" = 1 ] && suffix=-safe; file="$OUT/$v$suffix.png"
    "$CHROME" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=1 \
      --allow-file-access-from-files --virtual-time-budget=3000 \
      --window-size="$(size "$v")" --screenshot="$PWD/$file" "file://$PWD/art.html?v=$v&safe=$safe" >/dev/null 2>&1
  done
  # Apple refuses images with an alpha channel.
  python3 -c 'import sys; from PIL import Image; [Image.open(f).convert("RGB").save(f) for f in sys.argv[1:]]' "$OUT/$v.png" "$OUT/$v-safe.png"
  echo "$OUT/$v.png"
done
