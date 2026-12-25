#!/bin/sh
# Restores Qualcomm's libraries (ci/qualcomm.lock, about 110 MB to download) into the add-on modules that only
# Qualcomm phones get from Google Play:
#
#   qualcomm/runtime  the ONNX Runtime plugin, the GPU library and what both processors share
#   qualcomm/npu      the NPU library
#   qualcomm/compiler its compiler, for the generations without a compiled detector
#   qualcomm/v73 ...  the code for one chip generation: the phone's half (Stub), the NPU's half (Skel);
#                     v73 also the text detector compiled for it (tools/compile-qualcomm-detector.sh)
#
# Without them the app builds as before and reads on the CPU. QUALCOMM_SOURCE=<dir> takes the files
# from a local directory instead of downloading.
set -eu
APP="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=../../ci/qualcomm.lock
. "$APP/../ci/qualcomm.lock"
# shellcheck source=../../ci/onnxruntime.lock
. "$APP/../ci/onnxruntime.lock"
CACHE="$APP/recognition/build/qualcomm"
BASE=https://repo1.maven.org/maven2/com/qualcomm/qti
PLUGIN="onnxruntime-android-qnn-$QNN_PLUGIN_VERSION.aar"
RUNTIME="qnn-runtime-$QNN_RUNTIME_VERSION.aar"
mkdir -p "$CACHE"
sha() { shasum -a 256 "$1" | cut -d' ' -f1; }
fetch() { # url file sha256
  if [ -f "$CACHE/$2" ] && [ "$(sha "$CACHE/$2")" = "$3" ]; then return; fi
  if [ -n "${QUALCOMM_SOURCE:-}" ] && [ -f "$QUALCOMM_SOURCE/$2" ]; then cp "$QUALCOMM_SOURCE/$2" "$CACHE/$2"
  else curl -fsSL --retry 3 -o "$CACHE/$2" "$1/$2"; fi
  [ "$(sha "$CACHE/$2")" = "$3" ] || { echo "SHA-256 mismatch for $2: $(sha "$CACHE/$2")" >&2; rm -f "$CACHE/$2"; exit 1; }
}
fetch "$BASE/onnxruntime-android-qnn/$QNN_PLUGIN_VERSION" "$PLUGIN" "$QNN_PLUGIN_SHA256"
fetch "$BASE/qnn-runtime/$QNN_RUNTIME_VERSION" "$RUNTIME" "$QNN_RUNTIME_SHA256"
fetch "$ORT_REDUCED_URL" "$QNN_V73_DETECTOR_ASSET" "$QNN_V73_DETECTOR_SHA256"

place() { # module aar library...
  target="$APP/qualcomm/$1/src/main/jniLibs/arm64-v8a"; aar="$2"; shift 2
  rm -rf "$target"
  mkdir -p "$target"
  for lib in "$@"; do unzip -oqj "$CACHE/$aar" "jni/arm64-v8a/lib$lib.so" -d "$target"; done
}
place runtime "$RUNTIME" QnnSystem QnnGpu
unzip -oqj "$CACHE/$PLUGIN" jni/arm64-v8a/libonnxruntime_providers_qnn.so -d "$APP/qualcomm/runtime/src/main/jniLibs/arm64-v8a"
# Qualcomm's third-party notices go with its libraries.
mkdir -p "$APP/qualcomm/runtime/src/main/assets/licenses"
unzip -p "$CACHE/$RUNTIME" NOTICE.txt > "$APP/qualcomm/runtime/src/main/assets/licenses/QUALCOMM-NOTICE.txt"
place npu "$RUNTIME" QnnHtp
place compiler "$RUNTIME" QnnHtpPrepare
for v in 73 75 79 81; do place "v$v" "$RUNTIME" "QnnHtpV${v}Stub" "QnnHtpV${v}Skel"; done
compiled="$APP/qualcomm/v73/src/main/assets/models/ocr2-npu"
rm -rf "$compiled"
mkdir -p "$compiled"
tar -xzf "$CACHE/$QNN_V73_DETECTOR_ASSET" -C "$compiled"
echo "Qualcomm libraries restored: plugin $QNN_PLUGIN_VERSION, runtime $QNN_RUNTIME_VERSION"
