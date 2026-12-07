#!/bin/sh
# Restores the recognition model binaries that are not in git.
#
#   tools/fetch_models.sh            download the ink model (too large for git) into assets, and the
#                                    TFLite Web runtime for the browser build into web-runtime/
#   tools/fetch_models.sh --all      also regenerate the small OCR graphs and label tables that are
#                                    committed, from Google's ML Kit artifact on Google Maven
#                                    (needs Python 3.12 with flatbuffers and ai_edge_litert)
#
# The ink model is Google ML Kit Digital Ink Recognition's Chinese LSTM, downloaded from the same URL
# the ML Kit SDK (com.google.mlkit:digital-ink-recognition 19.0.0) uses for the "zh-Hani-CN" model.
# Both the archive and the extracted model are checked against SHA-256.
set -eu
SRC="${CHINESE_HANDWRITING_DIR:-/Users/marc/Documents/code/chinese-handwritting}"
HERE="$(cd "$(dirname "$0")" && pwd)"
DST="$HERE/../src/androidMain/assets/models"
mkdir -p "$DST/ocr" "$DST/ink"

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
echo "ink model restored"

# The Web build runs the same graphs with the TFLite Web runtime (SIMD build) of
# @tensorflow/tfjs-tflite 0.0.1-alpha.10, from the npm CDN.
WEB="$HERE/../web-runtime"
mkdir -p "$WEB"
for name in tflite_web_api_cc_simd.js tflite_web_api_cc_simd.wasm; do
  curl -fsSL -o "$WEB/$name" "https://cdn.jsdelivr.net/npm/@tensorflow/tfjs-tflite@0.0.1-alpha.10/wasm/$name"
done
check "$WEB/tflite_web_api_cc_simd.js" d5c71816525140d7a35b59a908d3b07d42741576630e647d246c19c6fa72d63d
check "$WEB/tflite_web_api_cc_simd.wasm" 40f49cc2d458ec09bb43db160e9e55f4b3c790a4c1d1fa280f8a61796296cf8e
echo "web runtime restored"

if [ "${1:-}" = "--all" ]; then
  # The OCR graphs and label maps are taken from Google's own ML Kit artifact on Google Maven
  # (com.google.mlkit:text-recognition-chinese), pinned by version and SHA-256. Only the files are
  # used; the library itself is not a dependency of the app.
  PY="${PYTHON:-/opt/homebrew/bin/python3.12}"
  PYDEPS="${RECOGNITION_PYTHONPATH:-$SRC/web-ocr/research/python}" # flatbuffers, ai_edge_litert
  MLKIT_VERSION=16.0.1
  MLKIT_SHA=cb81f8036a6410e036cff88350ee8548e5258ff6f9e2ffbc7455defa7f672dbe
  TMP="$(mktemp -d)"
  trap 'rm -rf "$TMP"' EXIT
  curl -fsSL -o "$TMP/mlkit.aar" \
    "https://dl.google.com/android/maven2/com/google/mlkit/text-recognition-chinese/$MLKIT_VERSION/text-recognition-chinese-$MLKIT_VERSION.aar"
  check "$TMP/mlkit.aar" "$MLKIT_SHA"
  unzip -q "$TMP/mlkit.aar" 'assets/mlkit-google-ocr-models/*' -d "$TMP/aar"
  M="$TMP/aar/assets/mlkit-google-ocr-models"
  LINES="$M/gocr/gocr_models/line_recognition_legacy_mobile"
  cp "$M/taser/detector/rpn_text_detector_mobile_space_to_depth_quantized_mbv2_v1.tflite" "$DST/ocr/detector.tflite"
  cp "$M/taser/segmenter/tflite_script_detector_0.3.conv_model" "$DST/ocr/script-encoder.tflite"
  cp "$M/taser/segmenter/tflite_script_detector_0.3.lstm_model" "$DST/ocr/script-decoder.tflite"
  for pair in hani:Hani latn:Latn; do
    name="${pair%%:*}"
    dir="$LINES/${pair##*:}_ctc/optical"
    cp "$dir/conv_model.fb" "$DST/ocr/$name-encoder.tflite"
    # The recogniser decoders are repackaged so their pre-softmax logits are a graph output.
    PYTHONPATH="$PYDEPS" "$PY" "$HERE/repack_decoder.py" "$dir/lstm_model.fb" "$DST/ocr/$name-decoder.tflite"
    "$PY" "$HERE/label_map.py" "$dir/assets.extra/LabelMap.pb" "$DST/ocr/$name-labels.txt"
  done
  "$PY" - "$SRC" "$DST" <<'PY'
import json, sys
src, dst = sys.argv[1:3]
labels = json.load(open(f"{src}/native-ink/models/labels.json", encoding="utf-8"))
assert not any("\n" in label for label in labels)
open(f"{dst}/ink/labels.txt", "w", encoding="utf-8", newline="").write("\n".join(labels) + "\n")
PY
  echo "OCR graphs and label tables regenerated from ML Kit $MLKIT_VERSION (Google Maven)"
fi
