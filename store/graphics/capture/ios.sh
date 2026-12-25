#!/usr/bin/env bash
# Takes the App Store captures in the iOS Simulator and renders the images from them. One command a device:
#
#   ./ios.sh iphone                 build the app, take every shot, render store/images/appstore/en-US/iphone
#   ./ios.sh ipad13 ocr,grammar     only these shots
#   ./ios.sh iphone widgets         the Home Screen and Lock Screen with the widgets
#   LOCALE=zh-Hans ./ios.sh iphone  the Chinese images (zh-Hans or zh-Hant), which have shots of their own
#   ./ios.sh duo-outer              iPhone Duo folded; held sideways; duo-inner is open and upright (set it in the Simulator first)
#
# SKIP_BUILD=1 reuses the last build; RENDER=0 only takes the captures; TREES=1 also writes each screen's element tree, to fix a tap that misses.
# Each device has its own simulator, "SZ Store <device>", made on the first run and kept: its widgets
# stay where they were put, and later runs only update the app.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../../.." && pwd)
form=${1:?usage: ios.sh iphone|ipad13|duo-outer|duo-inner [shot,shot…]}
shots=${2:-}
export LOCALE=${LOCALE:-en-US}
case $LOCALE in en-US) photo=sign; language=en-US ;; zh-Hans) photo=menu; language=zh-Hans-CN ;; zh-Hant) photo=menu; language=zh-Hant-TW ;;
  *) echo "unknown language $LOCALE" >&2; exit 2 ;; esac
build="${BUILD_DIR:-$repo/work/store-capture}"

landscape=0; screen=0
case $form in
  iphone)    name="SZ Store iPhone"; type="iPhone 17 Pro"; size=1206x2622 ;;
  ipad13)    name="SZ Store iPad";   type="iPad Pro 13-inch (M5)"; size=2064x2752 ;;
  duo-outer) name="SZ Store Duo";    type="iPhone Duo"; size=2034x1398; landscape=1 ;;
  duo-inner) name="SZ Store Duo";    type="iPhone Duo"; size=2006x2852; screen=1 ;;   # the panel has one more each way
  *) echo "unknown device $form" >&2; exit 2 ;;
esac

# A new simulator takes 2-3 GB and a full disk stops everything else on the Mac.
room() {
  local free; free=$(df -m /System/Volumes/Data | awk 'END {print $4}')
  [ "$free" -ge "$1" ] || { echo "Only $free MB free, $1 MB needed: make room first." >&2; exit 1; }
}
if [ "${SKIP_BUILD:-0}" = 1 ] && xcrun simctl list devices | grep -q "$name ("; then room 2500; else room 5000; fi

if [ "${SKIP_BUILD:-0}" != 1 ]; then
  echo "Building the app…"
  xcodebuild build -project "$repo/app/iosApp/SZDict.xcodeproj" -scheme SZDict -configuration Debug \
    -destination 'generic/platform=iOS Simulator' ARCHS=arm64 -derivedDataPath "$build/app" -quiet
fi
xcodebuild build-for-testing -project "$here/StoreShots.xcodeproj" -scheme StoreShots \
  -destination 'generic/platform=iOS Simulator' ARCHS=arm64 -derivedDataPath "$build/driver" -quiet > "$build/driver.log" 2>&1 ||
  { grep -E 'error:' "$build/driver.log" >&2; exit 1; }

# An iPhone Duo may report "Data Migration Failed" though it works, on its second start at the latest, so
# this goes by the Home Screen's process instead.
start() {
  local i
  for i in 1 2; do
    xcrun simctl bootstatus "$1" -b >/dev/null 2>&1 && return
    sleep 20
    xcrun simctl spawn "$1" launchctl list 2>/dev/null | grep -q '^[0-9].*com.apple.SpringBoard' && return
    xcrun simctl shutdown "$1" 2>/dev/null || true
  done
  echo "The simulator does not start." >&2; exit 1
}

udid=$(xcrun simctl list devices -j | python3 -c '
import json, sys
print(next((d["udid"] for r in json.load(sys.stdin)["devices"].values() for d in r if d["name"] == sys.argv[1] and d["isAvailable"]), ""))' "$name")
if [ -z "$udid" ]; then
  udid=$(xcrun simctl create "$name" "$type")
fi
start "$udid"
# The simulator's own language: English while the script finds its way through iOS, the image's for the widget screens.
speak() {
  [ "$(xcrun simctl spawn "$udid" defaults read -g AppleLanguages 2>/dev/null | tr -d '() ",\n')" = "$1" ] && return
  xcrun simctl spawn "$udid" defaults write -g AppleLanguages -array "$1"
  xcrun simctl spawn "$udid" defaults write -g AppleLocale -string "${1%%-*}_${1##*-}"   # zh-Hans-CN: zh_CN
  # With a 12-hour clock, as in Taiwan, the Lock Screen shows the real time instead of the 12:00 set below.
  [ "$1" = en-US ] || xcrun simctl spawn "$udid" defaults write -g AppleICUForce24HourTime -bool true
  xcrun simctl shutdown "$udid"
  start "$udid"
}
# The widgets are placed once a simulator; the mark goes when the simulator does.
placed="$HOME/Library/Developer/CoreSimulator/Devices/$udid/data/store-widgets-placed"
# An iPad's status bar has the date and the app's name, so its app screens are taken in the image's language too.
if { [ "$shots" = widgets ] && [ -e "$placed" ]; } || { [ "$shots" != widgets ] && [ "$form" = ipad13 ]; }; then speak "$language"; else speak en-US; fi
# Siri would download about 2 GB of its own into the simulator.
xcrun simctl spawn "$udid" defaults write com.apple.assistant.support "Assistant Enabled" -bool false || true
# The picker shows the newest photo first. The tall one would be a strip on the folded, wide screen.
if [[ -z $shots || ,$shots, = *,ocr,* ]]; then
  xcrun simctl addmedia "$udid" "$here/../assets/ocr-$photo-$([ $landscape = 1 ] && echo wide || echo close).jpg"
fi
app="$build/app/Build/Products/Debug-iphonesimulator/SZDict.app"
if [ "$shots" = widgets ]; then   # a copy whose widgets have only words that fit
  rm -rf "$build/widgets"; mkdir -p "$build/widgets"
  cp -Rc "$app" "$build/widgets/"
  app="$build/widgets/SZDict.app"
  python3 "$here/widget_words.py" "$app/assets/data/mandarin-widget.json"
  codesign --force --sign - --preserve-metadata=identifier,entitlements "$app" 2>/dev/null
fi
xcrun simctl install "$udid" "$app"
# 12:00 and full bars.
# A fixed day: the Lock Screen takes the weekday from another year, and this one reads well (Thu 7 Dec).
noon=$(python3 -c 'import datetime as d; n = d.datetime(2026, 12, 7, 12).astimezone(); print(n.astimezone(d.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z"))')
bar() {
  xcrun simctl status_bar "$udid" override --time "$noon" --operatorName "" --batteryState charged --batteryLevel 100 --wifiBars 3 --cellularBars 4 >/dev/null
}
bar
xcrun simctl privacy "$udid" grant photos com.szdict.app
xcrun simctl privacy "$udid" grant microphone com.szdict.app
xcrun simctl privacy "$udid" grant camera com.szdict.app 2>/dev/null || true

# For the Weather wallpaper, which shows the sky of the place at this hour: Shenzhen's, or by night another place's
# where it is day and clear (SKY=latitude,longitude; Phoenix is 33.4484,-112.0740).
sky=${SKY:-22.5431,114.0579}
# Off for the app's screens, where it would put a location arrow beside the clock.
if [ "$shots" = widgets ]; then
  xcrun simctl location "$udid" set "$sky"
  xcrun simctl privacy "$udid" grant location-always com.apple.Posters.WeatherPosterApp
else
  xcrun simctl location "$udid" clear
  xcrun simctl privacy "$udid" revoke location-always com.apple.Posters.WeatherPosterApp || true
fi

room 2500
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
test=testShots
day=$(python3 "$here/word_day.py" "$build/app/Build/Products/Debug-iphonesimulator/SZDict.app/assets/data/mandarin.db" 火锅)
lock=0; [ "$form" = iphone ] && lock=1
[ "$shots" = widgets ] && test=testWidgets
if [ $test = testWidgets ]; then look=${LOOK:-light}; else look=light; fi
xcrun simctl ui "$udid" appearance $look
run=$(ls "$build"/driver/Build/Products/*.xctestrun | head -1)
[ -n "$shots" ] && export TEST_RUNNER_SHOTS="$shots"
export TEST_RUNNER_OUT="$out" TEST_RUNNER_LOCALE="$LOCALE" TEST_RUNNER_LANDSCAPE=$landscape TEST_RUNNER_TREES="${TREES:-0}" TEST_RUNNER_DAY="$day" TEST_RUNNER_LOCK=$lock TEST_RUNNER_SCREEN=$screen
drive() {
  xcodebuild test-without-building -xctestrun "$run" -destination "id=$udid" -derivedDataPath "$out/results" \
    -only-testing:"StoreShotsUITests/StoreShots/$1" 2>&1 | grep --line-buffered -E 'SAVED|MISS|error:|TEST EXECUTE' | tee "$out/log" || true
  grep -q 'EXECUTE SUCCEEDED' "$out/log"
}
missed=0
if [ $test = testWidgets ] && [ ! -e "$placed" ]; then
  if drive testSetWallpaper && { [ $lock = 0 ] || drive testPlaceLockWidgets; } &&
    drive testPlaceWidgets && drive testClearPage; then touch "$placed"
  else echo "The widgets were not placed: see MISS above." >&2; exit 1; fi
fi
[ $test = testWidgets ] && [ "$LOCALE" != en-US ] && { speak "$language"; bar; xcrun simctl location "$udid" set "$sky"; }
drive $test || missed=1

# The Home Screen of a folded Duo stays upright however the phone is held. Its picture is kept on its side,
# like the others of that display, and the template stands the whole phone up.
[ $test = testWidgets ] && [ "$form" = duo-outer ] && sips -r 270 "$out/widgets.png" >/dev/null
captures="$here/../captures/$LOCALE/$form"
mkdir -p "$captures"
bad=0
ls "$out"/*.png >/dev/null 2>&1 || { echo "No shot was taken." >&2; exit 1; }
[ "${TREES:-0}" = 1 ] && { mkdir -p "$build/trees/$form"; cp "$out"/*.txt "$out"/step-*.png "$build/trees/$form/" 2>/dev/null || true; }
rm -f "$out"/step-*.png
for png in "$out"/*.png; do
  got=$(sips -g pixelWidth -g pixelHeight "$png" | awk '/pixel/ {print $2}' | paste -sd x -)
  if [ "$got" != "$size" ]; then echo "$(basename "$png") is $got, not $size: is the right display on?" >&2; bad=1; continue; fi
  cp "$png" "$captures/"
done
[ $bad = 0 ] || exit 1
[ "${RENDER:-1}" = 0 ] || "$here/../render.sh" "$form"
[ $missed = 0 ] || { echo "Some shots missed a step: see MISS above." >&2; exit 1; }
