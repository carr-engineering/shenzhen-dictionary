# Static pages for szdict.com

Plain HTML pages that paint at once and can be indexed (GLB-113, ARCH-146); the Compose app takes over
when the visitor needs it. They share colours and fonts with the app, not code: one renderer in
`generate.py`, one stylesheet and one script in `assets/`. Python standard library only (3.9+).

- **`generate.py`** runs in the release workflow on the built distribution and writes the fixed pages
  (`/`, `/yue`, `/reading`, `/ocr`, `/zh/hsk`, `/zh/hsk/{level}`, `/credits`, `/404`), the HSK search
  list, `robots.txt` and the sitemaps into `<dist>/pages/`, plus a copy of itself and `server.py` in
  `pages/_renderer/`. No word page is written to disk.
- **`server.py`** renders word pages on request, `/{mode}-{script}/word/{headword}/{reading}`
  (GLB-110), from the release's datasets, and answers earlier `/{mode}/word/{natural key}` links with
  a 301. On the host it runs from `current/pages/_renderer/` (`ci/szdict-pages.service`, Caddy rules
  in `app/README.md`, "Static pages").
- **`assets/site.js`**: store banner, examples button, stroke animation (from `/strokes/*.hzb`), HSK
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

