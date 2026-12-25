#!/usr/bin/env bash
# Draws the strokes of the site's word pages and practice sheets, app/web-strokes/<version>/strokes/<n>.hzb (never
# committed), from the release of github.com/carr-engineering/shenzhen-strokes that the app uses: strokesVersion in
# app/gradle.properties. The library itself comes from Maven Central. Takes a few minutes, once per version.
#
# Usage: app/tools/stage-strokes.sh [checkout of the library]
#        Without one, the release's tag is cloned into .ci/src/strokes. Needs uv.
set -euo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
ROOT="$(cd "$APP/.." && pwd)"
VERSION="$(sed -n 's/^strokesVersion=//p' "$APP/gradle.properties")"
[ -n "$VERSION" ] || { echo "strokesVersion is missing in app/gradle.properties" >&2; exit 1; }
OUT="$APP/web-strokes/$VERSION"

# What the files are made from; an explicit checkout is always drawn.
INPUTS="$(cat "$ROOT/pipeline/strokes/web_shards.py" "$ROOT/pipeline/strokes/parts.tsv" | git hash-object --stdin)"
if [ $# = 0 ] && [ -f "$OUT/strokes/4095.hzb" ] && [ "$(cat "$OUT/inputs" 2>/dev/null)" = "$INPUTS" ]; then
  echo "The word page strokes of shenzhen-strokes $VERSION are up to date"
  exit 0
fi

LIBRARY="${1:-}"
if [ -z "$LIBRARY" ]; then
  LIBRARY="$ROOT/.ci/src/strokes"
  if [ ! -d "$LIBRARY/.git" ] || [ "$(git -C "$LIBRARY" describe --tags --always)" != "v$VERSION" ]; then
    rm -rf "$LIBRARY"
    git -c advice.detachedHead=false clone -q --depth 1 --branch "v$VERSION" \
      https://github.com/carr-engineering/shenzhen-strokes.git "$LIBRARY"
  fi
fi

rm -f "$OUT/inputs"
uv run -q --no-project --python 3.14 --with numpy==2.5.5 python "$ROOT/pipeline/strokes/web_shards.py" \
  "$LIBRARY" "$OUT/strokes"
if [ $# = 0 ]; then echo "$INPUTS" > "$OUT/inputs"; fi
