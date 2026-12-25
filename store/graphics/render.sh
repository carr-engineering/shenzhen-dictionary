#!/usr/bin/env bash
# Renders the store images from captures/ into ../images/<store>/<locale>/<form>/NN-<slide>.jpg, the files the
# release workflow uploads. Several at a time, so a whole store takes seconds.
# Usage: ./render.sh [form ...]      (default: every form, the feature graphic and the search banner)
#        LOCALE=zh-Hans JOBS=6 ./render.sh iphone      (default: LOCALE=en-US)
set -euo pipefail
cd "$(dirname "$0")"

export CHROME="${CHROME:-/Applications/Google Chrome.app/Contents/MacOS/Google Chrome}"
export LOCALE="${LOCALE:-en-US}"
IMAGES=../images
ALL="iphone ipad13 duo-outer duo-inner search-banner phone tablet7 tablet10 foldable desktop feature"

# The App Store frames come from the iOS Simulator's artwork on this Mac (Xcode); draw them once.
[ -f frames/frames.js ] || xcrun swift tools/frames.swift frames
# The Google Play ones come from the Android SDK's emulator skins.
[ -f frames/frames-android.js ] || python3 tools/android_frames.py frames

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
export tmp

# width height output page?query
shot() {
  local dir png; dir=$(mktemp -d "$tmp/XXXXXX"); png="$dir/image.png"
  "$CHROME" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=1 --user-data-dir="$dir/profile" \
    --allow-file-access-from-files --virtual-time-budget=3000 \
    --window-size="$1,$2" --screenshot="$png" "file://$PWD/$4" >/dev/null 2>&1
  [ -s "$png" ] || { echo "Chrome drew nothing for $3" >&2; return 1; }
  # JPEG: no alpha channel, which both stores refuse, and small enough to keep in git.
  magick "$png" -alpha off -sampling-factor 4:4:4 -quality 93 -strip "$3"
}
export -f shot

# The listing of $LOCALE: the Chinese one has slides of its own.
export LISTING='global.window = {}; require("./slides.js"); const L = { ...window.LISTING, ...(process.env.LOCALE.startsWith("zh") ? window.LISTING.chinese : {}) };'
order() { # store -> its slides, in order
  node -e "$LISTING"'console.log(L.order[process.argv[1]].join(" "))' "$1"
}
slides() { # store form width height
  local dir="$IMAGES/$1/$LOCALE/$2" i=0 slide size
  mkdir -p "$dir" && rm -f "$dir"/*.jpg
  for slide in $(order "$1"); do
    i=$((i + 1)); size="$3 $4"
    if [ "$2" = foldable ]; then size=$(node -e "$LISTING"'const f = L.forms[L.foldable[process.argv[1] - 1]]; console.log(f.w, f.h)' $i); fi
    echo "$size $dir/$(printf '%02d' $i)-$slide.jpg template.html?locale=$LOCALE&form=$2&slide=$slide"
  done
}

for form in ${@:-$ALL}; do
  case $form in
    iphone)    slides appstore iphone 1206 2622 ;;
    ipad13)    slides appstore ipad13 2064 2752 ;;
    duo-outer) slides appstore duo-outer 2034 1398 ;;
    duo-inner) slides appstore duo-inner 2007 2853 ;;
    search-banner)
      mkdir -p "$IMAGES/appstore/$LOCALE"
      echo "3840 2560 $IMAGES/appstore/$LOCALE/search-banner.jpg art.html?v=search-wall&locale=$LOCALE" ;;
    phone)     slides play phone 1080 1920 ;;
    tablet7)   slides play tablet7 1080 1920 ;;
    tablet10)  slides play tablet10 2560 1440 ;;
    # Google Play has no API for these two; they are uploaded by hand in Play Console.
    foldable)  slides play foldable 0 0 ;;
    desktop)   slides play desktop 2560 1440 ;;
    feature)
      mkdir -p "$IMAGES/play/$LOCALE"
      echo "1024 500 $IMAGES/play/$LOCALE/feature.jpg template.html?locale=$LOCALE&form=feature" ;;
    *) echo "unknown form $form; one of: $ALL" >&2; exit 2 ;;
  esac
done | xargs -P "${JOBS:-6}" -L 1 bash -c 'shot "$@"' _
echo "rendered ${*:-everything} into store/images"
