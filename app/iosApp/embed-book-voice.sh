#!/bin/sh
# Xcode build phase "Embed book voice": puts NeuTTS.framework into the app when it is staged
# (tools/stage-book-voice.sh). Its own copy of the language data stays out: the app ships only the
# two languages it reads, in assets/book-voice.
set -eu
source="$SZDICT_BOOK_VOICE/NeuTTS.framework"
target="$TARGET_BUILD_DIR/$FRAMEWORKS_FOLDER_PATH/NeuTTS.framework"
rm -rf "$target"
[ -d "$source" ] || exit 0
mkdir -p "$target"
rsync -a --exclude neutts-data --exclude Headers --exclude Modules --exclude _CodeSignature "$source/" "$target/"
if [ "${CODE_SIGNING_ALLOWED:-YES}" = "YES" ] && [ -n "${EXPANDED_CODE_SIGN_IDENTITY:-}" ]; then
  codesign --force --sign "$EXPANDED_CODE_SIGN_IDENTITY" --timestamp=none --generate-entitlement-der "$target"
fi
