#!/bin/sh
# Restores the two static runtimes the iOS build links (ios-frameworks/, not in git), each pinned by
# URL and SHA-256: TensorFlowLiteC.xcframework of the CocoaPods binary release (handwriting) and the
# ONNX Runtime xcframework (OCR). Run by ./gradlew :recognition:fetchIosFrameworks, which the iOS
# cinterop tasks depend on. Does nothing for a runtime whose pinned version is already in place.
#
# ONNX Runtime is the reduced build pinned in ci/onnxruntime.lock (only the operators of the OCR
# models, ci/build-onnxruntime.sh) once that lock names an asset; until then, the full upstream
# static build below.
set -eu
VERSION=2.17.0
URL="https://dl.google.com/tflite-release/ios/prod/tensorflow/lite/release/ios/release/32/20240729-115310/TensorFlowLiteC/2.17.0/0c10b3543e01f547/TensorFlowLiteC-2.17.0.tar.gz"
SHA256=9667b476015f136e5b332ce040e12822c4ac6d5c58947882ddc809cdff0fb99e
HERE="$(cd "$(dirname "$0")" && pwd)"
DST="$HERE/../ios-frameworks"
ORT_VERSION=1.28.2
ORT_URL="https://github.com/csukuangfj/onnxruntime-libs/releases/download/v$ORT_VERSION/onnxruntime-ios-static-xcframework-$ORT_VERSION.xcframework.zip"
ORT_SHA256=2c2299acbb461d26d4bac4bc85985d40e7c7177ed6072703ae0846d88b0b4599
# shellcheck source=../../../ci/onnxruntime.lock
. "$HERE/../../../ci/onnxruntime.lock"
if [ -n "$ORT_IOS_ASSET" ]; then
  ORT_VERSION="$ORT_IOS_VERSION reduced"
  ORT_URL="$ORT_REDUCED_URL/$ORT_IOS_ASSET"
  ORT_SHA256="$ORT_IOS_SHA256"
fi
mkdir -p "$DST"
TMP="$(mktemp -d "$DST/.fetch.XXXXXX")"
trap 'rm -rf "$TMP"' EXIT

# current <stamp file> <version line> <framework>: the pinned version is already in place.
current() { [ -f "$DST/$1" ] && [ "$(cat "$DST/$1")" = "$2" ] && [ -d "$DST/$3" ]; }

# download <url> <sha256> <file>
download() {
  curl -fsSL -o "$TMP/$3" "$1"
  actual="$(shasum -a 256 "$TMP/$3" | cut -d' ' -f1)"
  [ "$actual" = "$2" ] || { echo "SHA-256 mismatch for $1: $actual" >&2; exit 1; }
}

if ! current TensorFlowLiteC.version "$VERSION $SHA256" TensorFlowLiteC.xcframework; then
  download "$URL" "$SHA256" TensorFlowLiteC.tar.gz
  # Only the core runtime: the CoreML and Metal delegates in the same archive are not used.
  tar -xzf "$TMP/TensorFlowLiteC.tar.gz" -C "$TMP" --strip-components=2 "TensorFlowLiteC-$VERSION/Frameworks/TensorFlowLiteC.xcframework"
  rm -rf "$DST/TensorFlowLiteC.xcframework"
  mv "$TMP/TensorFlowLiteC.xcframework" "$DST/TensorFlowLiteC.xcframework"
  echo "$VERSION $SHA256" > "$DST/TensorFlowLiteC.version"
  echo "TensorFlowLiteC $VERSION restored"
fi

if ! current onnxruntime.version "$ORT_VERSION $ORT_SHA256" onnxruntime.xcframework; then
  download "$ORT_URL" "$ORT_SHA256" onnxruntime.zip
  unzip -q "$TMP/onnxruntime.zip" -d "$TMP/ort"
  [ -d "$TMP/ort/onnxruntime.xcframework" ] || { echo "onnxruntime.xcframework not found in $ORT_URL" >&2; exit 1; }
  rm -rf "$DST/onnxruntime.xcframework"
  mv "$TMP/ort/onnxruntime.xcframework" "$DST/onnxruntime.xcframework"
  echo "$ORT_VERSION $ORT_SHA256" > "$DST/onnxruntime.version"
  echo "ONNX Runtime $ORT_VERSION restored"
fi
