#!/usr/bin/env bash
# Restores the voices for books (MED-100, ARCH-210) from the archive pinned in ci/book-voice.lock, which
# tools/stage-book-voice.sh --pack made. Without it the apps build and read books with the system's voice.
set -euo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=../../ci/book-voice.lock
. "$APP/../ci/book-voice.lock"
if [[ -z "$BOOK_VOICE_ASSET" ]]; then echo "No voices for books are pinned yet (ci/book-voice.lock)."; exit 0; fi
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
curl -fsSL --retry 3 -o "$TMP/voice.tar.gz" "$BOOK_VOICE_URL/$BOOK_VOICE_ASSET"
actual="$(shasum -a 256 "$TMP/voice.tar.gz" | cut -d' ' -f1)"
[[ "$actual" == "$BOOK_VOICE_SHA256" ]] || { echo "SHA-256 mismatch for $BOOK_VOICE_ASSET: $actual" >&2; exit 1; }
mkdir "$TMP/files" && tar -xzf "$TMP/voice.tar.gz" -C "$TMP/files"
# Archives made before 2026-12-28 have the folder's former name.
if [[ -d "$TMP/files/bookvoicepack" ]]; then mv "$TMP/files/bookvoicepack" "$TMP/files/bookvoices"; fi
cp -R "$TMP/files/." "$APP/"
echo "voices for books restored: $BOOK_VOICE_ASSET"
