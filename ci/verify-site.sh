#!/bin/sh
# Checks a deployed szdict.com against the distribution that was just uploaded:
#
#   ci/verify-site.sh <base-url> <dist-dir>
#
# The live version.json and sw.js must be the uploaded ones, and the hosting rules of app/README
# ("Web", "Static pages") must hold: app-only routes serve index.html, pages serve the release's
# pages/ folder and word pages come from the word page service, /privacy serves privacy.html,
# WebAssembly is served as application/wasm with Brotli, the service worker and dataset manifest are
# never cached.
set -eu
BASE="$1"
DIST="$2"
fail() { echo "::error::$*"; exit 1; }
sha() { shasum -a 256 | cut -d' ' -f1; }
header() { # url header-name [accept-encoding]
  curl -fsS -o /dev/null -D - -H "Accept-Encoding: ${3:-identity}" "$1" | tr -d '\r' |
    awk -v h="$(echo "$2" | tr 'A-Z' 'a-z')" -F': ' 'tolower($1) == h { print $2 }'
}

# The new release is live (the switch is atomic, but allow for a slow edge of a few seconds).
for _ in 1 2 3 4 5 6; do
  [ "$(curl -fsS "$BASE/version.json" | sha)" = "$(sha < "$DIST/version.json")" ] && break
  sleep 5
done
[ "$(curl -fsS "$BASE/version.json" | sha)" = "$(sha < "$DIST/version.json")" ] || fail "version.json is not the deployed one"
[ "$(curl -fsS "$BASE/sw.js" | sha)" = "$(sha < "$DIST/sw.js")" ] || fail "sw.js is not the deployed one"

index="$(sha < "$DIST/index.html")"
for route in "/zh/search?app=1" "/yue/search?app=1" /settings; do
  [ "$(curl -fsS "$BASE$route" | sha)" = "$index" ] || fail "$route does not serve index.html"
done
# Without ?app the search route is the mode's home page, which runs the search (GLB-113). A host that has
# not taken these rules over from app/README.md yet still answers with the app shell.
for mode in zh yue; do
  search="$(curl -fsS "$BASE/$mode/search" | sha)"
  if [ "$search" = "$index" ]; then
    echo "::warning::/$mode/search is still the app shell: apply app/README.md, \"Static pages\", on the host"
  else
    [ "$search" = "$(sha < "$DIST/pages/$mode.html")" ] || fail "/$mode/search serves neither pages/$mode.html nor index.html"
  fi
done
status() { curl -s -o /dev/null -w '%{http_code}' "$1"; }

# Static pages (GLB-113). The host's rules change once, after the first release that has pages is live
# (app/README.md, "Static pages"); until then "/" is still the app shell, and these checks only warn.
if [ "$(curl -fsS "$BASE/" | sha)" = "$index" ]; then
  echo "::warning::szdict.com does not serve the static pages yet: apply app/README.md, \"Static pages\", on the host"
else
  [ "$(curl -fsS "$BASE/" | sha)" = "$(sha < "$DIST/pages/index.html")" ] || fail "/ does not serve pages/index.html"
  for route in /zh /yue /reading /ocr /credits /zh/hsk /zh/hsk/3; do
    [ "$(curl -fsS "$BASE$route" | sha)" = "$(sha < "$DIST/pages$route.html")" ] || fail "$route does not serve pages$route.html"
  done
  for path in /assets/site.css /zh/hsk/words.json /robots.txt /sitemap.xml; do
    [ "$(curl -fsS "$BASE$path" | sha)" = "$(sha < "$DIST/pages$path")" ] || fail "$path is not pages$path"
  done
  # The handover: an app route with ?app is the app shell.
  for route in "/?app=1" "/reading?app=1" "/zh/hsk/3?app=1"; do
    [ "$(curl -fsS "$BASE$route" | sha)" = "$index" ] || fail "$route does not serve index.html"
  done
  word="/zh-hans/word/%E7%94%B5%E8%84%91/dian4-nao3"
  curl -fsS "$BASE$word" | grep -qF "<link rel=\"canonical\" href=\"https://szdict.com$word\">" || fail "$word is not the word page of 电脑"
  [ "$(curl -fsS "$BASE$word?app=1" | sha)" = "$index" ] || fail "$word?app=1 does not serve index.html"
  [ "$(status "$BASE/zh-hans/word/%E7%94%B5%E8%84%91/dian4")" = 404 ] || fail "an unknown word URL did not return 404"
  [ "$(status "$BASE/zh/word/ffffffffffffffff")" = 404 ] || fail "an unknown natural key did not return 404"
  # Grammar lessons (GLB-117) need their path in the host's rules (app/README.md); until then the app shell answers.
  for mode in zh yue; do
    curl -fsSL "$BASE/$mode/grammar/ao4j4x" | grep -qF '<link rel="canonical" href="https://szdict.com/zh/grammar/' ||
      echo "::warning::/$mode/grammar/ is not routed to the page service yet: apply app/README.md, \"Static pages\", on the host"
  done
  for path in /pages/index.html /pages/_renderer/generate.py /_renderer/server.py; do
    [ "$(status "$BASE$path")" = 404 ] || fail "$path is served"
  done
fi
[ "$(curl -fsS "$BASE/privacy" | sha)" = "$(sha < "$DIST/privacy.html")" ] || fail "/privacy does not serve privacy.html"
code="$(curl -s -o /dev/null -w '%{http_code}' "$BASE/missing-file-$$.js")"
[ "$code" = 404 ] || fail "a missing asset returned $code, expected 404"

wasm="$(cd "$DIST" && ls ./*.wasm | head -n 1 | sed 's|^\./||')"
[ "$(header "$BASE/$wasm" content-type br)" = "application/wasm" ] || fail "$wasm is not served as application/wasm"
[ "$(header "$BASE/$wasm" content-encoding br)" = "br" ] || fail "$wasm is not served with Brotli"
for path in /sw.js /index.html /data/manifest.json; do
  [ "$(header "$BASE$path" cache-control)" = "no-cache" ] || fail "$path is not served with Cache-Control: no-cache"
done
[ "$(curl -fsS "$BASE/data/manifest.json" | sha)" = "$(sha < "$DIST/data/manifest.json")" ] || fail "data/manifest.json differs"
# App Links and Universal Links (GLB-111): the uploaded files, as JSON, not rewritten to the app.
for path in /.well-known/assetlinks.json /.well-known/apple-app-site-association; do
  [ "$(curl -fsS "$BASE$path" | sha)" = "$(sha < "$DIST$path")" ] || fail "$path is not the deployed one"
  [ "$(header "$BASE$path" content-type)" = "application/json" ] || fail "$path is not served as application/json"
done
echo "$BASE serves $(cat "$DIST/version.json")"
