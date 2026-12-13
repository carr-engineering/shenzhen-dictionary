#!/bin/bash
# Drives SZ Dict on a connected iPhone or iPad for the App Review screen recording (store/app-review/recording.md).
#
#   run.sh calibrate [device]   every screen once, quickly, with element trees and screenshots saved
#   run.sh record [device]      the full paced flow, starting from the Home Screen
#
# device: a UDID or a name as `xcrun devicectl list devices` shows it; default the one connected iPhone,
# else the one connected iPad. PACE=1.3 run.sh record slows every pause by 30%.
# While the flow runs, "SAY:" lines make this Mac speak Mandarin and "SHOW:"/"HIDE:" show the sign photo.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
mode=${1:-record}
wanted=${2:-}
sign="$here/../../graphics/assets/ocr-sign.jpg"
out="$here/out"
mkdir -p "$out"

case $mode in
  calibrate) test=testScreens; dump=1 ;;
  record) test=testReviewFlow; dump=${DUMP:-0} ;;
  *) echo "usage: $0 calibrate|record [device]" >&2; exit 2 ;;
esac

devices_json=$(mktemp)
trap 'rm -f "$devices_json"' EXIT
xcrun devicectl list devices --json-output "$devices_json" >/dev/null
udid=$(python3 -I - "$devices_json" "$wanted" <<'PY'
import json, sys
devices = json.load(open(sys.argv[1]))["result"]["devices"]
wanted = sys.argv[2]
def udid(d): return d["hardwareProperties"].get("udid", "")
def name(d): return d["deviceProperties"].get("name", "")
def connected(d):
    c = d.get("connectionProperties", {})
    return c.get("tunnelState") == "connected" or c.get("pairingState") == "paired" and c.get("transportType") == "wired"
if wanted:
    hits = [d for d in devices if wanted in (udid(d), name(d), d.get("identifier"))]
else:
    live = [d for d in devices if connected(d)]
    hits = [d for d in live if d["hardwareProperties"].get("deviceType") == "iPhone"] or \
           [d for d in live if d["hardwareProperties"].get("deviceType") == "iPad"]
if not hits:
    sys.exit("No connected iPhone or iPad. Plug it in, unlock it, trust this Mac, and turn on Developer Mode.")
d = hits[0]
print(udid(d))
print(f"Using {name(d)} ({d['hardwareProperties'].get('productType')}, iOS {d['deviceProperties'].get('osVersionNumber')})", file=sys.stderr)
PY
)

stamp=$(date +%Y%m%d-%H%M%S)
result="$out/$mode-$stamp.xcresult"
log="$out/$mode-$stamp.log"

react() {
  local line
  while IFS= read -r line; do
    printf '%s\n' "$line"
    case $line in
      *"SAY: "*)
        local text=${line#*SAY: }
        say -v Tingting -r 150 "$text" &
        ;;
      *"SHOW: sign"*)
        open -a Preview "$sign"
        ;;
      *"HIDE: sign"*)
        osascript -e 'tell application "Preview" to close (every window whose name contains "ocr-sign")' >/dev/null 2>&1 || true
        ;;
      *"READY: "*)
        printf '\a\n>>> Start the screen recording on the device now (Control Center → Screen Recording).\n\n'
        ;;
      *"DONE: "*)
        printf '\a\n>>> Stop the screen recording now (tap the red status-bar pill).\n\n'
        ;;
    esac
  done
}

# Only lines worth reading: steps, markers, misses, errors, the result.
TEST_RUNNER_DUMP=$dump TEST_RUNNER_PACE=${PACE:-1} TEST_RUNNER_RECORD_WAIT=${RECORD_WAIT:-25} \
xcodebuild test \
  -project "$here/ReviewDriver.xcodeproj" -scheme ReviewDriver \
  -destination "id=$udid" -allowProvisioningUpdates \
  -only-testing:"ReviewDriverUITests/ReviewFlow/$test" \
  -resultBundlePath "$result" 2>&1 \
  | tee "$log" \
  | grep --line-buffered -E 'STEP:|SAY:|SHOW:|HIDE:|READY:|DONE:|MISS|error|failed|passed|TEST (SUCCEEDED|FAILED)|Signing|provision' \
  | react

echo "Log: $log"
echo "Result: $result"
if [ "$dump" = 1 ]; then
  attachments="$out/$mode-$stamp-attachments"
  xcrun xcresulttool export attachments --path "$result" --output-path "$attachments" >/dev/null 2>&1 \
    && echo "Element trees and screenshots: $attachments"
fi
