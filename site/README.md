# Static pages for szdict.com

Plain HTML pages that paint at once and can be indexed (GLB-113, ARCH-146); the Compose app takes over
when the visitor needs it. They share colours and fonts with the app, not code: one renderer in
`generate.py`, its interface labels in `ui.py`, one stylesheet and one script in `assets/`. Python
standard library only (3.9+).

- **`generate.py`** runs in the release workflow on the built distribution and writes the fixed pages
  (`/`, `/yue`, `/reading`, `/ocr`, `/zh/hsk`, `/zh/hsk/{level}`, `/credits`, `/404`), the HSK search
  list, `robots.txt` and the sitemaps into `<dist>/pages/` — each fixed page in English there and in
  Chinese under `pages/_hl/zh-Hans/` and `pages/_hl/zh-Hant/` — plus a copy of itself, `ui.py` and
  `server.py` in `pages/_renderer/`. No word page is written to disk.
- **`server.py`** renders word pages on request, `/{mode}-{script}/word/{headword}/{reading}`
  (GLB-110), from the release's datasets, and answers earlier `/{mode}/word/{natural key}` links with
  a 301, and English word pages `/en/word/{headword}` (GLB-116) from `data/packs/english.db` when the
  release has it, and grammar lessons `/{mode}/grammar/{slug}-{id}` (GLB-117) from `data/packs/grammar.db`. On the host it runs from `current/pages/_renderer/` (`ci/szdict-pages.service`, Caddy rules
  in `app/README.md`, "Static pages").
- **`ui.py`**: the interface labels in English, Simplified and Traditional Chinese (GLB-115), the
  `?hl=` rule, and the English pack's marker tables (n. → Noun, [医] → Medicine …).
- **`assets/site.js`**: the language switch (labels swapped in place, `?hl=` and
  `localStorage["szdict.ui.lang"]` updated),  store banner, examples button, stroke animation (from `/strokes/*.hzb`, 4,096 small files with the app's drawings), HSK
  search and filters, and the handover: it stores the dataset through the app's own workers when the
  connection allows (or when asked) and opens the app at the same URL with `?app=1`.

```bash
cd app && ./gradlew :composeApp:wasmJsBrowserDistribution && cd ..
dist=app/composeApp/build/dist/wasmJs/productionExecutable
python3 site/generate.py --data "$dist/data" --out "$dist/pages"
python3 site/server.py --release "$dist" --preview --port 8090   # also serves static files like Caddy
SZDICT_DATA="$dist/data" python3 -m unittest discover -s site
```

In the preview, `?net=cellular` or `?net=wifi` forces the download rule and `?device=ios` or
`?device=android` the store banner. The reading slug rule exists twice, here and in
`Routes.readingSlug` (app/core); `test_site.py` and `RoutesTest` hold the same cases.


**Interface languages (GLB-115).** `?hl=zh-Hans` or `?hl=zh-Hant` selects the language; none is
English. Every label in a page is marked (`data-t="key"`, attribute labels `data-ta="attr:key"`) and the
page carries the labels it used in all three languages (`<script id="ui-labels">`), which is all
`site.js` needs to switch without a reload. Each page declares itself canonical in its language and its
versions as `hreflang` alternates (word pages: see `word_languages` in `generate.py`). To add a label,
add its three texts to `ui.LABELS` (same `{arguments}` in each; `LabelsTest` checks).

**Grammar (GLB-117).** `GrammarDataset` reads `packs/grammar.db`. A lesson page is written in Simplified and its
Chinese elements carry the Traditional text (`data-hant`), which the page's switch puts in place; the level
pages list the points (`#grammar`). Descriptions in three languages go through `ui.own`.

**English word pages (GLB-116).** `/en/word/{headword}` — the pack's `en.word` percent-encoded (space
`%20`, case kept), so the segment decodes to the headword; `en_word_url` writes it, and another
spelling of the same `en.key` or an inflected form answers 301 to it. Audio:
`/data/packs/audio-en/{slug[:2]}/{slug}.ogg`, speech synthesis when it is missing. Sitemap: the 50,000
most useful headwords (`EN_SITEMAP_WORDS`).

Caddy needs the English route next to the word routes, and the Chinese fixed pages for `?hl=`
(already in `app/README.md`, "Static pages"; `/data/packs/audio-en/*` is a plain file under the
release's data and must stay before the app-shell fallback):

```caddyfile
	@hidden path /pages /pages/* /_renderer /_renderer/* /_hl /_hl/*
	@handover {
		query app=*
		path_regexp ^/(|zh|yue|zh/hsk|zh/hsk/[1-7]|reading|ocr|privacy|(zh|yue)-(hans|hant)/word/[^/]+/[^/]+|en/word/[^/]+|(zh|yue)/grammar/[^/]+)/?$
	}
	@words path_regexp ^/((zh|yue)-(hans|hant)/word/[^/]+/[^/]+|(zh|yue)/word/[0-9a-f]{16}|en/word/[^/]+|(zh|yue)/grammar/[^/]+)/?$
	@hlRoot {
		query hl=zh-Hans hl=zh-Hant
		path /
	}
	rewrite @hlRoot /pages/_hl/{query.hl}/index.html
	@hlPage {
		query hl=zh-Hans hl=zh-Hant
		path_regexp hlp ^/(zh|yue|zh/hsk|zh/hsk/[1-7]|reading|ocr|credits)/?$
	}
	rewrite @hlPage /pages/_hl/{query.hl}/{re.hlp.1}.html
```

The tests (`python3 -m unittest discover -s site`) build a tiny `english.db` after `contract/SCHEMA.md`
themselves; with `SZDICT_DATA` they also render Chinese word pages in each language.
