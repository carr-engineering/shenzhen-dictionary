#!/usr/bin/env bash
# Stages the voices for books (NeuTTS Mini 1, MED-100, ARCH-210) from a NeuTTS checkout with the model files and the
# built libraries, and packs what CI needs. Nothing staged is committed.
#
#   tools/stage-book-voice.sh <neutts checkout> <folder with the two .gguf files> [--pack <folder for the archives>]
#
# The checkout is NeuTTS 2.0.1 (commit 508ae30) with app/bookvoice/neutts-pinyin.patch applied (git apply): it adds typed
# pinyin (ARCH-211) and the switch NEUTTS_ZH_EN_ONLY. In it, before: runtime/scripts/build_android.sh and, for iOS, runtime/scripts/build_apple.sh --slices
# "ios ios-sim", both with NEUTTS_ZH_EN_ONLY=ON (no other languages) and
# NEUTTS_TELEMETRY_URL= NEUTTS_TELEMETRY_DEFAULT=-1, so the library can send nothing.
#
#   app/bookvoice/libs/                              the Android library and its header
#   app/bookvoice/ios-frameworks/                    NeuTTS.xcframework
#   app/bookvoices/src/main/assets/book-voice/    the model, the voices for Mandarin and English, the notices
set -euo pipefail
SRC="$1"; MODELS="$2"; PACK=""
[[ "${3:-}" == "--pack" ]] && PACK="$4"
APP="$(cd "$(dirname "$0")/.." && pwd)"
DIST="$SRC/runtime/dist"
grep -q " pinyin; " "$SRC/runtime/dist/android/include/neutts.h" || { echo "NeuTTS was built without app/bookvoice/neutts-pinyin.patch" >&2; exit 1; }
OUT="$APP/bookvoices/src/main/assets/book-voice"

mkdir -p "$APP/bookvoice/libs/arm64-v8a" "$APP/bookvoice/libs/include" "$OUT/voices" "$OUT/licenses"
cp "$DIST/android/libs/arm64-v8a/libneutts.so" "$APP/bookvoice/libs/arm64-v8a/"
cp "$SRC/runtime/include/neutts.h" "$APP/bookvoice/libs/include/"
rm -f "$OUT"/*.neutts-*   # caches NeuTTS writes beside the model when it runs on a Mac
cp "$MODELS"/neutts-{backbone,decoder}-q8_0.gguf "$OUT/"
# The text front-end's data: only the two languages the app reads.
rm -rf "$OUT/neutts-data"; mkdir -p "$OUT/neutts-data"
# The app says how every character is read: without the phrase pinyin and the word cutting 0.3 MB instead of 14.
python3 "$APP/tools/trim-voice-pinyin.py" "$DIST/android/neutts-data/zh_g2p.bin" "$OUT/neutts-data/zh_g2p.bin"
cp -R "$DIST/android/neutts-data/base" "$DIST/android/neutts-data/english" "$OUT/neutts-data/"
cp "$SRC/LICENSE" "$OUT/licenses/NeuTTS-LICENSE.txt"
# Clause 4 (b): the library is a changed version, and says so.
printf 'NeuTTS 2.0.1 by Neuphonic, changed for SZ Dict in December 2026: Chinese text can carry typed pinyin, and the library has no languages but Chinese and English.\nThe change: app/bookvoice/neutts-pinyin.patch in the source code of the app. The Chinese pinyin data (zh_g2p.bin) is shortened by app/tools/trim-voice-pinyin.py.\n' > "$OUT/licenses/NeuTTS-CHANGES.txt"
cp "$SRC/THIRD_PARTY_NOTICES.md" "$OUT/licenses/NeuTTS-THIRD_PARTY_NOTICES.txt"
python3 - "$SRC/neutts/voices" "$OUT/voices" <<'PY'
import json, shutil, sys
src, out = sys.argv[1:]
voices = {k: v for k, v in json.load(open(f"{src}/voices.json")).items() if v["language"] in ("zh", "en")}
for name in voices: shutil.copy(f"{src}/{name}.mtv", out)
# The one reading in these samples that the shortened pinyin data has otherwise.
voices["wei"]["transcript"] = voices["wei"]["transcript"].replace("原子", "原子{zi3}")
json.dump(voices, open(f"{out}/voices.json", "w"), ensure_ascii=False, indent=1)
PY
if [[ -d "$DIST/apple/NeuTTS.xcframework" ]]; then
  rm -rf "$APP/bookvoice/ios-frameworks"; mkdir -p "$APP/bookvoice/ios-frameworks"
  for slice in ios-arm64 ios-arm64-simulator; do [[ -d "$DIST/apple/NeuTTS.xcframework/$slice" ]] || { echo "no $slice slice" >&2; exit 1; }; done
  cp -R "$DIST/apple/NeuTTS.xcframework" "$APP/bookvoice/ios-frameworks/"
fi
du -sh "$OUT" "$APP/bookvoice"/*/ | sed "s#$APP/##"

if [[ -n "$PACK" ]]; then
  mkdir -p "$PACK"
  COPYFILE_DISABLE=1 tar -C "$APP" -czf "$PACK/book-voice.tar.gz" bookvoice/libs bookvoice/ios-frameworks bookvoices/src/main/assets/book-voice
  sha="$(shasum -a 256 "$PACK/book-voice.tar.gz" | cut -d' ' -f1)"
  mv "$PACK/book-voice.tar.gz" "$PACK/book-voice-${sha:0:8}.tar.gz"
  echo "Upload $PACK/book-voice-${sha:0:8}.tar.gz to the build-inputs release, then in ci/book-voice.lock:"
  echo "BOOK_VOICE_ASSET=book-voice-${sha:0:8}.tar.gz"
  echo "BOOK_VOICE_SHA256=$sha"
fi
