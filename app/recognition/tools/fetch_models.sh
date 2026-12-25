#!/bin/sh
# Restores the handwriting model binaries that are not in git.
#
#   tools/fetch_models.sh                download the ink model (too large for git) into assets, with its
#                                        ONNX conversion for Android (pack_ink_onnx.py), and the
#                                        TFLite Web runtime that runs it in the browser build into web-runtime/
#   tools/fetch_models.sh --ink-labels   also regenerate the committed ink label table (assets ink/labels.txt)
#                                        from the reverse-engineering workspace ($CHINESE_HANDWRITING_DIR)
#
# The ink model is Google ML Kit Digital Ink Recognition's Chinese LSTM, downloaded from the same URL
# the ML Kit SDK (com.google.mlkit:digital-ink-recognition 19.0.0) uses for the "zh-Hani-CN" model.
# Both the archive and the extracted model are checked against SHA-256.
set -eu
SRC="${CHINESE_HANDWRITING_DIR:-/Users/marc/Documents/code/chinese-handwritting}"
HERE="$(cd "$(dirname "$0")" && pwd)"
DST="$HERE/../src/androidMain/assets/models"
mkdir -p "$DST/ink"

check() { # file sha256
  actual="$(shasum -a 256 "$1" | cut -d' ' -f1)"
  [ "$actual" = "$2" ] || { echo "SHA-256 mismatch for $1: $actual" >&2; exit 1; }
}

INK_URL="https://dl.google.com/handwriting/models/lstm.chinese.tflite_4_192.tflite.20181109.zip"
INK_ZIP="$(mktemp -t ink-model.XXXXXX)"
trap 'rm -f "$INK_ZIP"' EXIT
curl -fsSL -o "$INK_ZIP" "$INK_URL"
check "$INK_ZIP" 76d3c0c8307adfaaaad0715a7501d84500685bb83280e048899cc312a4c1453a
unzip -p "$INK_ZIP" chinese_lstm_4x192.tflite > "$DST/ink/chinese_lstm_4x192.tflite"
check "$DST/ink/chinese_lstm_4x192.tflite" b14fd839784b72c4872b0e923815baf1b42734326059145a63ef338a6d866f65
# Android runs the graph with ONNX Runtime, as it does OCR: the same weights, converted.
command -v uv > /dev/null || { echo "uv is needed to convert the ink model (https://docs.astral.sh/uv/)" >&2; exit 1; }
uv run --no-project --python 3.12 --with onnx==1.23.2 --with numpy==2.5.4 --with protobuf==7.36.2 --with tflite==2.18.0 \
  "$HERE/pack_ink_onnx.py" "$DST/ink/chinese_lstm_4x192.tflite" "$DST/ink/chinese_lstm_4x192.onnx"
check "$DST/ink/chinese_lstm_4x192.onnx" 90ccb1700eb055675c5fd3d13daa95a550d4f510024495d5149862fd40f501d6
echo "ink model restored"

# The Web build runs the same graph with the TFLite Web runtime (SIMD build) of
# @tensorflow/tfjs-tflite 0.0.1-alpha.10, from the npm CDN.
WEB="$HERE/../web-runtime"
mkdir -p "$WEB"
for name in tflite_web_api_cc_simd.js tflite_web_api_cc_simd.wasm; do
  curl -fsSL -o "$WEB/$name" "https://cdn.jsdelivr.net/npm/@tensorflow/tfjs-tflite@0.0.1-alpha.10/wasm/$name"
done
check "$WEB/tflite_web_api_cc_simd.js" d5c71816525140d7a35b59a908d3b07d42741576630e647d246c19c6fa72d63d
check "$WEB/tflite_web_api_cc_simd.wasm" 40f49cc2d458ec09bb43db160e9e55f4b3c790a4c1d1fa280f8a61796296cf8e
echo "web runtime restored"

if [ "${1:-}" = "--ink-labels" ]; then
  PY="${PYTHON:-/opt/homebrew/bin/python3.12}"
  "$PY" - "$SRC" "$DST" <<'PY'
import json, sys
src, dst = sys.argv[1:3]
labels = json.load(open(f"{src}/native-ink/models/labels.json", encoding="utf-8"))
assert not any("\n" in label for label in labels)
open(f"{dst}/ink/labels.txt", "w", encoding="utf-8", newline="").write("\n".join(labels) + "\n")
PY
  echo "ink label table regenerated"
fi
