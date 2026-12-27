#!/usr/bin/env bash
# Packs the staged voices for books as the asset pack Apple hosts for the iOS app (ARCH-212): needs Xcode 26 and the
# files of tools/fetch-book-voice.sh or tools/stage-book-voice.sh.
#
#   tools/pack-ios-book-voice.sh <folder for the archive>
#
# Upload (App Store Connect keeps every version; the pack is reviewed like a build):
#   xcrun altool --upload-asset-pack <archive> --apple-id <the app's Apple ID> --apiKey <key> --apiIssuer <issuer> --wait
# Once it is ready there, BOOK_VOICE_IOS_HOSTED=true in ci/book-voice.lock leaves the voices out of the app.
set -euo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
[[ $# == 1 ]] || { echo "usage: tools/pack-ios-book-voice.sh <folder for the archive>" >&2; exit 2; }
mkdir -p "$1"; OUT="$(cd "$1" && pwd)/book-voice.aar"
cd "$APP/bookvoicepack/src/main/assets"
[[ -f book-voice/neutts-backbone-q8_0.gguf ]] || { echo "The voices are not staged: run app/tools/fetch-book-voice.sh" >&2; exit 1; }
# Caches NeuTTS writes beside the model when it runs on a Mac.
[[ -z "$(find book-voice -name '*.neutts-*')" ]] || { echo "Remove the *.neutts-* caches in $PWD/book-voice first" >&2; exit 1; }
xcrun ba-package package "$APP/iosApp/book-voice-pack.json" --output-path "$OUT" --quiet
ls -l "$OUT"
