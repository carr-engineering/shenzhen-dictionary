#!/bin/sh
# Restores the reduced Android ONNX Runtime pinned in ci/onnxruntime.lock (only the operators of the
# OCR and speech models, built by ci/build-onnxruntime.sh), not in git:
#
#   recognition/libs/onnxruntime-android.aar     replaces com.microsoft.onnxruntime:onnxruntime-android
#                                                (recognition/build.gradle.kts uses it when present)
#   voice/src/main/jniLibs/arm64-v8a/*.so        sherpa-onnx's JNI library linked against that
#                                                runtime, replacing the AAR's statically linked one
#                                                (run after tools/fetch-voice-model.sh)
#
# With no asset in the lock, removes both, so the build uses the full upstream runtimes.
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$HERE/../.."
# shellcheck source=../../../ci/onnxruntime.lock
. "$APP/../ci/onnxruntime.lock"
AAR="$APP/recognition/libs/onnxruntime-android.aar"
JNI="$APP/voice/src/main/jniLibs/arm64-v8a"
CACHE="$APP/recognition/build/ort-reduced"

if [ -z "$ORT_ANDROID_ASSET" ]; then
  rm -f "$AAR"
  echo "ONNX Runtime: full upstream runtime (no reduced build pinned)"
  exit 0
fi
mkdir -p "$CACHE"
# download <asset> <sha256>: into the cache, verified; kept between runs.
download() {
  if [ -f "$CACHE/$1" ] && [ "$(shasum -a 256 "$CACHE/$1" | cut -d' ' -f1)" = "$2" ]; then return; fi
  curl -fsSL --retry 3 -o "$CACHE/$1.part" "$ORT_REDUCED_URL/$1"
  actual="$(shasum -a 256 "$CACHE/$1.part" | cut -d' ' -f1)"
  [ "$actual" = "$2" ] || { rm -f "$CACHE/$1.part"; echo "SHA-256 mismatch for $1: $actual" >&2; exit 1; }
  mv "$CACHE/$1.part" "$CACHE/$1"
}
download "$ORT_ANDROID_ASSET" "$ORT_ANDROID_SHA256"
download "$SHERPA_ANDROID_ASSET" "$SHERPA_ANDROID_SHA256"
[ -f "$JNI/libsherpa-onnx-jni.so" ] || { echo "run tools/fetch-voice-model.sh first" >&2; exit 1; }
mkdir -p "$(dirname "$AAR")"
cp "$CACHE/$ORT_ANDROID_ASSET" "$AAR"
# The sherpa build's libraries replace the AAR's; its runtime comes from the ONNX Runtime AAR.
rm -f "$JNI/libonnxruntime.so"
tar -xzf "$CACHE/$SHERPA_ANDROID_ASSET" -C "$(dirname "$JNI")"
echo "reduced ONNX Runtime $ORT_ANDROID_VERSION restored"
