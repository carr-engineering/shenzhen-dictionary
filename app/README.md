# Shenzhen Dictionary — app

Kotlin Multiplatform + Compose Multiplatform. Targets: Android, iOS (iPhone and iPad), and Web (Kotlin/Wasm, Compose on a canvas).

| Module | Contents |
|--------|----------|
| `core` | shared engine: store, search, segmentation, lattice decoder, domain facade (`com.szdict.core.api`) |
| `composeApp` | UI, state holders, Android platform layer (widget, shortcuts, share targets), iOS platform layer (`iosMain`), Web platform layer (`wasmJsMain`) |
| `iosApp` | Xcode project hosting the `composeApp` framework: Swift entry point, Info.plist, icon, entitlements, the HSK widget extension |
| `speech` | standalone iOS sherpa-onnx benchmark (not in the app: iOS Voice uses the system's on-device `SpeechAnalyzer`) |
| `recognition` | OCR with per-character alternatives and handwriting. OCR on Android and iOS: PP-OCRv4 detector, orientation classifier and PP-OCRv6 Small recogniser on ONNX Runtime (`ocr2`); OCR on Web: the extracted graphs on the TFLite Web runtime in a worker (`ocr`). Handwriting: ONNX Runtime on Android (the same weights, converted by `tools/pack_ink_onnx.py`), TensorFlow Lite C on iOS, the TFLite Web runtime on Web |
| `voice` | sherpa-onnx streaming Paraformer wrapper (Android Voice) |

## One-time setup (large files are not in git)

```bash
uv run pipeline/fetch.py && uv run pipeline/packs/build_packs.py && uv run pipeline/build.py   # datasets + packs -> pipeline/out
uv run pipeline/packs/build_packs.py --only audio && uv run pipeline/build.py   # first time only: leaves out Cantonese clips no entry uses
app/tools/stage-strokes.sh           # strokes of the site's word pages, for Web builds -> app/web-strokes (a few minutes; again after changing strokesVersion)
(cd app && ./gradlew :recognition:fetchModels)   # handwriting model (Google ML Kit's download) and the TFLite Web runtime
(cd app && ./gradlew :recognition:fetchOcr2Models)   # shared OCR models (16 MB; downloads 31 MB from ModelScope, needs uv)
sh app/recognition/tools/fetch_ort_web.sh   # ONNX Runtime Web for OCR (~15 MB)
app/tools/fetch-voice-model.sh       # Android Voice: sherpa-onnx library + voice model (~280 MB)
app/tools/fetch-qualcomm.sh          # optional: Qualcomm NPU/GPU add-ons of the Play bundle (110 MB)
(cd app && uv run --no-project --with fonttools --with cffsubr tools/stage-app-fonts.py)   # iOS/Android interface font with rare characters (below)
```

`opencc-kmp` is resolved from `../opencc-kmp/.cache/maven`.

## Build and test

`composeApp` holds the screens and everything the platforms share, with the Android platform code in its
`androidMain`. `androidApp` makes the Android app of it: `MainActivity`, the manifest, signing, the `play` and
`direct` flavours, and the packaging of datasets, voices and add-ons. `iosApp` is its counterpart for iOS.
The Android Gradle plugin is 9.1 because Kotlin 2.4.0 supports nothing newer; raise Kotlin before it.

```bash
cd app
./gradlew :core:jvmTest :composeApp:testAndroidHostTest :recognition:testAndroidHostTest
./gradlew :androidApp:assembleDirectDebug   # or assembleDirectRelease (R8, debug-signed); see "Voice model delivery"
```

- **OCR on Android and iOS.** `recognition/tools/fetch_ocr2_models.sh` restores `det.onnx`,
  `cls.onnx`, `rec.onnx` and `rec-labels.txt` into `recognition/src/androidMain/assets/models/ocr2/`
  (pinned URLs and SHA-256; the recogniser is repacked with float16 weight storage, byte-identical
  to the evaluated file). Android packages them as assets and runs them with
  `com.microsoft.onnxruntime:onnxruntime-android` 1.24.3 (arm64); iOS gets them
  through `stageIosAssets` and runs them on the statically linked onnxruntime xcframework. The
  Web build serves the same models with ONNX Runtime Web. The browser downloads them on first
  use of OCR. Without the models the mobile apps build with a warning and OCR fails
  with an error. `RECOGNITION_OCR2_IMAGES=<dir of png> RECOGNITION_OCR2_OUT=<dir> ./gradlew
  :recognition:testAndroidHostTest --tests '*Ocr2BenchmarkRun*'` runs the pipeline on the host and
  writes results that `ocr-baseline/tools/score.py` scores.
- **Reduced ONNX Runtime.** The mobile apps can link an ONNX Runtime built with only the kernels
  their models use. `uv run recognition/tools/ort_ops_config.py` (from `app/`, on Apple silicon)
  writes `recognition/ort/ios.config` (the OCR models) and `recognition/ort/android.config` (OCR
  and the speech model), from the graphs as shipped and as ONNX Runtime optimises them; rerun it
  whenever a model changes (the workflow checks it). `.github/workflows/onnxruntime.yml` builds the
  runtimes from those configs with `ci/build-onnxruntime.sh` — a static xcframework with the CPU and
  Core ML providers for iOS, and for Android the Java AAR (CPU and XNNPACK) plus
  sherpa-onnx's JNI library linked against it, so the APK carries one runtime instead of two — and
  publishes them to the `onnxruntime-reduced` release. Pinning the assets in `ci/onnxruntime.lock`
  switches the builds over: `fetch_ios_frameworks.sh` restores the reduced xcframework and
  `recognition/tools/fetch_ort_android.sh` (after `fetch-voice-model.sh`) the AAR and sherpa
  libraries. With the lock empty, the full upstream runtimes are used. Android is pinned (since
  2026.12.08: about 10 MB less to download); iOS still uses the full runtime. To build the Android
  assets by hand on a Mac: `brew install cmake ninja pkgconf openjdk@17`, NDK r28 or newer, a Python
  3.12 with `flatbuffers`, then `JAVA_HOME=<JDK 17> ANDROID_HOME=… ANDROID_NDK_HOME=…
  CMAKE_POLICY_VERSION_MINIMUM=3.5 ci/build-onnxruntime.sh android <out>` (about 20 minutes on an
  M4); upload them to the release and pin their names and SHA-256 sums. Never replace a pinned asset.
- **NPU and GPU (`ARCH-201`).** The text detector moves to a faster processor where the phone has one
  the app can use; everything else, and every phone without one, stays on the CPU.
  - *iPhone and iPad:* ONNX Runtime's Core ML provider, already in the linked framework. Nothing to set up.
  - *Android:* `tools/fetch-qualcomm.sh` restores Qualcomm's libraries (110 MB) into the add-on modules
    `qualcomm/{runtime,npu,compiler,v73,v75,v79,v81}`; with them in place the Play bundle carries seven add-ons,
    which Google Play installs only on the chips of `androidApp/device_targeting_config.xml`. Without
    them the app builds as before. A new chip needs a line there and in `QualcommChips.HEXAGON`, and a
    new generation its own module.
    V73 phones get the detector compiled ahead, from `tools/compile-qualcomm-detector.sh` on a connected
    Snapdragon 8s Gen 3; run it again after a change of `ci/qualcomm.lock` or of the detector, upload the
    file to the release `onnxruntime-reduced` and pin it in the lock. The other generations get
    Qualcomm's compiler instead (`:qualcomm_compiler`) and compile on the phone.
  - The direct APK never contains the add-ons. To try them on a phone, add its set to the installed
    direct APK of the same version: `adb install-multiple -r -p engineering.carr.szdict <runtime, npu and
    v73 APKs>`, from `./gradlew :androidApp:assembleDirectRelease :qualcomm_runtime:assembleDirectRelease …`.
    Installing the direct APK alone afterwards removes them. `adb logcat -s OcrDetector` shows what the app decided.
  - `ocr-baseline/tools/pack_npu_detector.py` makes the NPU's detector from `det.onnx`.
- **Rare characters on Android.** Android's system CJK font (AOSP's Noto Sans CJK) has no glyph for
  2,435 of the 25,451 characters in the datasets, packs and interface text (the same set as the Web
  rare tier; `gen3` → 𫖱), and the system fallback never reaches a font the app brings, so — as on
  iOS — the glyphs are added to the interface font: `tools/stage-app-fonts.py` also writes
  `composeApp/build/android/fonts/sans-<weight>.otf` (Source Sans 3 + those characters from
  Plangothic, renamed "SZDict Sans", 1.07 MB each). `stageAndroidFonts` (on `preBuild`) packages
  them as the assets `fonts/` of every variant, stored uncompressed (`noCompress` "otf": Compose maps
  a weight in under a millisecond instead of inflating it); `AndroidAppFonts.kt` sets them as the
  interface family in `MainActivity` and the widget configuration. Without them the build warns and
  the app uses the Source Sans resources (rare characters as boxes); the release workflow stages them
  and passes `-PrequireAppFonts`, which makes their absence a build error. Release APK +4.8 MB. The
  recording `tools/android-system-cjk.txt` is Noto Sans CJK's coverage
  (`tools/stage-app-fonts.py --record-android NotoSansCJK-Regular.ttc`, pulled from an emulator's
  `/system/fonts`): only characters Noto lacks are added, so every other hanzi still comes from the
  system font, and phones with other system fonts get the same conservative set.
- **Voice model delivery (`VOICE-095`).** The voice model (226 MB) lives in the asset-pack module
  `voicepack/` (`voicepack/src/main/assets/voice-model/`, written by `tools/fetch-voice-model.sh`).
  The app has two flavours. `play` (Google Play: `bundlePlayRelease`) puts it in the bundle as the
  **on-demand** pack `voicepack`: the install leaves it out, and Voice asks the Play Store for it after
  the user taps `Download model` (`PlayVoiceModelPack` in `androidApp/src/play`, Play Asset Delivery; the
  Play Store downloads it, so the app still declares no `INTERNET` permission). `direct` (the APK of
  the GitHub release: `assembleDirectRelease`) packages the same files as assets. A Play APK built
  with `assemble` has no model, so test the Play flavour from the bundle:
  `bundletool build-apks --bundle=androidApp/build/outputs/bundle/playDebug/androidApp-play-debug.aab
  --output=/tmp/szdict.apks --local-testing` then `bundletool install-apks --apks=/tmp/szdict.apks`.
  With `--local-testing` the pack comes from the device's storage instead of the Play Store, so the
  download states can be tried offline; the real Play behaviour (the Wi-Fi hold above 200 MB, Play's
  mobile-data dialog) needs the internal testing track.
- **Natural voices for reading aloud (`MED-113`, `ARCH-210`, `ARCH-212`).** 89 MB in `bookvoices/`, written by
  `tools/fetch-book-voice.sh`. `play` delivers them as the on-demand pack `bookvoices`, which `--local-testing` above
  covers too, and `direct` packages them. The iOS app carries them unless it is built with `-PhostedBookVoice=true`
  (`ORG_GRADLE_PROJECT_hostedBookVoice=true xcodebuild …`); it then downloads the asset pack `book-voice` that
  `tools/pack-ios-book-voice.sh` makes and Apple hosts. That download works in builds from TestFlight and the App Store
  only, so leave the property out for a build you install by cable.
  Releases are built that way (`BOOK_VOICE_IOS_HOSTED` in `ci/book-voice.lock`): `ci/appstore-submit.py` sends the pack
  to review with the app until Apple has approved it once, and the workflow checks the archive for the voices or the marker.
  After switching between the two, build twice: Xcode looks at the staged folder before Gradle changes it.

## Web

```bash
cd app
./gradlew :composeApp:wasmJsBrowserDevelopmentRun     # http://localhost:8081 (webpack dev server)
./gradlew :composeApp:wasmJsBrowserDistribution       # composeApp/build/dist/wasmJs/productionExecutable
./gradlew :core:jvmTest --tests '*PureInflateTest*'   # the inflater used on Web against java.util.zip
```

Both tasks stage what the page fetches next to the app shell into `composeApp/build/web/static`
(never committed): `data/` (datasets, packs, audio and a `manifest.json` from `pipeline/out`),
`opencc/`, `strokes/`, `sqlite3/` (sqlite-wasm), `models/`, and `pwa/` (web app manifest, the
icon set — a square SVG favicon and PNGs drawn at their own size from the vector drawables of the
Android adaptive icon, with `any` and safe-zone `maskable` variants — and `privacy.html` rendered
from the `PrivacyPolicy*.kt` sources).

- **Speed.** [`tools/web-bench`](tools/web-bench/README.md) times common use of the release build against an
  earlier one, with the goal, the results so far and what was slow.
- **Datasets.** `data/manifest.json` carries the `dataset_version` and each file's size and
  SHA-256. The store worker (`wasmJsMain/resources/sqlite-worker.js`) downloads the active mode's
  dataset on the first visit, verifies it and keeps it in OPFS; a pointer file names the verified
  files. Later visits open the installed dataset without the network; the manifest is checked in
  the background, a changed file is downloaded and verified beside the one in use, and one write
  of the pointer file installs it for the next load (the app shows "Dictionary updated"; other
  tabs are told through a BroadcastChannel). Updates are full downloads — changesets are not built.
  The language model (`<mode>-lm.db`: 14 MB for Mandarin with the combination model, 4.9 MB for
  Cantonese) is fetched when a query first needs it; the search runs
  again when it arrives.
- **Service worker** (`sw.js`, distribution only). The distribution task writes the build's
  version and shell file list into it. It keeps the shell (start page, code, WebAssembly, workers,
  SQLite, the privacy page) for offline starts, answers every route with the start page, and
  keeps lazily fetched audio, OpenCC dictionaries, fonts and stroke graphics as they pass through.
  A new build installs beside the running one and takes over on the next load. The development
  server runs without it.
- **Latin font.** English, Pinyin and Jyutping are set in Source Sans 3 (SIL OFL 1.1) on every
  platform: the unmodified static OTFs of release 3.052R for weights 400/500/600/700 are Compose
  resources (`composeApp/src/commonMain/composeResources/font/`, 1.35 MB, with the licence under
  `files/`; `ui/theme/AppTypography.kt`). Chinese falls back per glyph to the platform's CJK font
  (system font on Android, PingFang on iOS — on both with rare characters added to the font, see Build and test and iOS below — the tiers below on Web). On Web they are part of the
  offline shell; `index.html` preloads them beside the code and the first frame waits for them,
  so text never appears in another face first (1.35 MB, 0.62 MB with Brotli).
- **CJK font.** Without preparation the app fetches the complete Noto Sans CJK (16 MB) of the glyph
  variant in use from the font host. `uv run --no-project --with fonttools tools/stage-web-fonts.py`
  cuts the SC, TC and HK variants into frequency tiers under `build/web/static/cjk/fonts` — about
  1.5 MB for the first, which also holds every character of the interface text. The
  release workflow stages them and the app fetches them in order. The page requests the first
  tier beside the code and dataset and waits for it before showing the app.
  The option
  `--full` stages the complete fonts for a deployment that must not ask the font host. The
  same run cuts the rare tier: the 2,432 characters of the datasets and packs that Noto Sans CJK
  lacks (mostly CJK Extensions B–J), from Plangothic P1 and P2 (SIL OFL 1.1; subsets renamed
  "SZDict Rare Han", as the licence's reserved name requires) into `rare-1.ttf` (0.51 MB) and
  `rare-2.ttf` (0.19 MB). A rare file is fetched only once the dictionary has handed the interface
  one of its characters (`ShownCharacters.kt`). Source fonts are downloaded from pinned URLs into
  `build/web/font-cache` and checked against pinned SHA-256s; `fonts/index.json` lists every staged
  file's SHA-256, which the app verifies before using it.
- **Compression.** `node tools/web-precompress.mjs` writes `.br` and `.gz` siblings into the
  distribution for hosts that serve precompressed files; otherwise the host must compress
  (the code is 4.6 MB with Brotli, 17 MB without).
- **Hosting.** Caddy serves static files. A first visit gets a [static page](#static-pages): the
  home, Reading, OCR, HSK and credits pages come from the release's `pages/` folder, and word pages
  from the word page service. The app takes over when the visitor needs it (`?app=1` on the same URL
  serves `index.html`). `/zh/search` and `/yue/search` show the mode's home page, which runs the
  search. Routes with no page of their own (`/settings`, `/voice`, `/zh/radicals`) use `index.html`; so does every route once the service worker has the dictionary. Caddy
  serves `/privacy` from `privacy.html` (the running app opens its own bundled copy); `sw.js`,
  `index.html`, `data/manifest.json` and the pages must be revalidated on every request
  (`Cache-Control: no-cache`).
- `http://localhost:8081/?selftest=1` runs the shared engine in the browser (search, entry, examples,
  decomposition, analysis and HSK in both modes) and logs `[selftest] …` lines to the console.
- `localStorage["szdict.debug"] = "1"` adds `window.szdictState()` (destination, query, side,
  counts, download state) for browser automation: the app draws on a canvas.
- OCR runs the shared PP-OCR models (`ocr2/`) with ONNX Runtime Web, and handwriting runs the
  Android ink graph in `recognition-worker.js` (TFLite Web runtime). The model files are staged under
  `models/` with a `manifest.json` (sizes, SHA-256, files per set); the browser downloads a set on
  first use, verifies it and keeps it in Cache Storage.
  `/?selftest=recognition&base=testdata/&ocr=a.png,b.png&ink=ink-fixtures.txt` runs both on files
  served under `base` (the module's `androidDeviceTest/assets/testdata`) and logs the results.

## Release and deploy

Every push to `main` runs `.github/workflows/release.yml` (for `dev`, see [Betas](#betas)):

1. **Version.** The next `YYYY.MM.DD-X` for today's UTC date (`REL-001`); `versionCode` is
   `YYYYMMDD × 100 + X` (`REL-002`). Gradle reads `-PappVersionName` / `-PappVersionCode`, and falls back
   to `appVersionName` in `gradle.properties` for local builds.
2. **Inputs that are not in git.**
   - `ci/publish-deps.sh` checks out opencc-kmp at the commit in `ci/deps.lock` and publishes it (bump the
     SHA there after pushing a library change), and draws the word pages' strokes with `app/tools/stage-strokes.sh`.
   - The stroke library, `engineering.carr:shenzhen-strokes-*`, comes from Maven Central. `strokesVersion` in
     `app/gradle.properties` picks the release. After changing it, run `app/tools/stage-strokes.sh`.
   - `ci/fetch-build-inputs.sh` restores `pipeline/out` from the snapshot pinned in
     `ci/build-inputs.lock` and runs `recognition/tools/fetch_models.sh`. The handwriting model comes
     from Google ML Kit's own download URL; the TFLite Web runtime comes from npm.
   - **To ship new data:** rebuild the dataset, run `ci/publish-build-inputs.sh` (needs `gh auth login`),
     and commit the rewritten lock file.
3. **Builds and tests.** The Web distribution, the release APK and the unit tests run in parallel.
   The APK is signed with the Play upload key of `engineering.carr.szdict` (repository secrets
   `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`).
   Without those variables, local release builds stay debug-signed.
4. **Deploy.** The precompressed distribution, plus a `version.json`, is uploaded over SSH
   (`DEPLOY_SSH_KEY`, `DEPLOY_KNOWN_HOSTS`) to `szdict-deploy@45.115.38.102`:
   - It goes into `/var/www/szdict/releases/<version>-<sha>/`, with unchanged files hard-linked from
     the live release.
   - It is then activated by atomically repointing `/var/www/szdict/current`. The last 5 releases are kept.
   - The key may only run the server's forced command `/usr/local/bin/szdict-deploy` (`ci/szdict-deploy`), which allows
     `current`, an rsync upload into `releases/` and `activate <release>`.
   - Caddy (`/etc/caddy/Caddyfile`) serves the hosting rules above, with HTTPS from Let's Encrypt and no
     access log. It speaks HTTP/1.1 and HTTP/2 only (global option `servers { protocols h1 h2 }`): over
     HTTP/3 (QUIC) browsers in mainland China fetched the site at ~15 KB/s against ~8 MB/s over TCP.
   - The distribution carries `/.well-known/assetlinks.json` (App Links: `engineering.carr.szdict`
     with the SHA-256 of the Play app-signing certificate, classical and post-quantum, and of the upload
     certificate that signs the direct APK) and
     `/.well-known/apple-app-site-association` (Universal Links: `9HCAA7296L.com.szdict.app`), both
     from `composeApp/src/wasmJsMain/resources/.well-known/` (`GLB-111`). The association file has no
     extension, so the Caddyfile sets its `Content-Type: application/json` (`@aasa`).
   - `ci/verify-site.sh` then checks the live site against the upload.
5. **Release.** Only after a successful deploy: the annotated tag and a GitHub Release with
   `szdict-<version>.apk`, `szdict-web-<version>.tar.gz` and `SHA256SUMS`.
6. **Stores.** In parallel, after the tests pass:
   - **Google Play:** the signed AAB goes to the production track (`ci/play-upload.py`, secret
     `PLAY_SERVICE_ACCOUNT_JSON`; the service account needs "Release to production" in Play Console).
   - **App Store:** a macOS runner archives the app with automatic signing (the App Store Connect API
     key creates the certificates and profiles), uploads it, then `ci/appstore-submit.py` waits for
     processing and submits it for review, released automatically once approved (secrets
     `ASC_KEY_ID`, `ASC_ISSUER_ID`, `ASC_PRIVATE_KEY`; the key needs the Admin or App Manager role).
   - **Release notes** for the GitHub Release, Play and the App Store are written by
     `ci/release-notes.py` from the commit subjects since the previous release, so write subjects as
     user-facing sentences. Each store gets only the commits that touch what it ships.

**Roll back** by reactivating an earlier release with the deploy key:
`ssh -i <deploy key> szdict-deploy@45.115.38.102 activate <version>-<sha>`.
Alternatively, as root, run `ln -sfn releases/<name> /var/www/szdict/current.tmp && mv -T /var/www/szdict/current.tmp /var/www/szdict/current` in `/var/www/szdict`.

### Betas

Every push to `dev` runs the same workflow as a beta (`REL-005`), **once the repository variable
`BETA_RELEASES` is `true`**; until then such a push does nothing. Like any push, one whose last commit says
`[skip ci]` starts nothing either.

- **Version:** `X` counts from 51 (releases use 1 to 50), reserved by a tag `beta/<version>`.
- **Google Play:** off for now (decision of 2026-12-27): a beta builds and uploads the Android app only while the repository
  variable `BETA_PLAY` is `true` as well. It then goes to the open testing track (`beta` in the API). A tester's phone has either the beta or the release,
  whichever has the higher number. The store listing is not touched. Set up once in Play Console: *Testing > Open
  testing*, its countries and, if wanted, a limit on testers; and the service account's "Release apps to testing tracks".
- **Web:** <https://beta.szdict.com>, from `/var/www/szdict-beta` (the last 2 betas are kept). It has its own word page
  service on port 8767 and the rules below, with `X-Robots-Tag: noindex`; it shares the English clips and the link
  preview images with szdict.com.
- **Never:** the App Store, the production track, szdict.com, a GitHub release.

Host setup, once: `ci/szdict-deploy` as `/usr/local/bin/szdict-deploy` (mode 755); `/var/www/szdict-beta/releases` owned
by `szdict-deploy`, with `current` pointing to a placeholder in it; `ci/szdict-pages-beta.service` and
`ci/szdict-pages-beta.path` in `/etc/systemd/system/`, then `sudo systemctl enable --now szdict-pages-beta.path` (it starts
the service when the first beta is live); a `beta.szdict.com` site in the Caddyfile; an A record for `beta`.

### Static pages

Search engines and first visits get HTML pages; the app (a canvas) takes over on the visitor's first
action that needs it (GLB-113, ARCH-146). Nothing of this is in git except the generator in `site/`.

- **Fixed pages.** The release workflow runs `site/generate.py`, which writes the home pages,
  Reading, OCR, the HSK overview and level pages, credits, 404, `robots.txt` and the sitemaps
  (every word URL, about 460,000) into the distribution's `pages/` folder, about 13 MB. It also
  copies itself and the word page service there (`pages/_renderer/`).
- **Interface languages** (GLB-115): every page also exists in Simplified and Traditional Chinese at
  the same path with `?hl=zh-Hans` / `?hl=zh-Hant` (fixed pages: copies in `pages/_hl/{lang}/`, picked
  by the Caddy rules below; word pages: rendered in that language by the service).
- **English word pages** (GLB-116): `/en/word/{headword}` from `data/packs/english.db`, rendered by the
  same service.
- **Grammar lesson pages** (GLB-117): `/{mode}/grammar/{slug}-{id}` from `data/packs/grammar.db`, rendered by the
  same service. The host's Caddy rules must include the path (below).
- **Word pages.** `/{mode}-{script}/word/{headword}/{reading}` (GLB-110) is rendered on request by
  `site/server.py` from the live release's datasets, in a millisecond or two; no word page is ever
  written to disk. Earlier links `/{mode}/word/{natural key}` answer 301 to the word URL. The service
  runs the code of the live release: when `current` moves it restarts itself on the new release.
  It keeps both datasets' indexes in memory, about 500 MB, and logs no requests.
- **Locally:** after `./gradlew :composeApp:wasmJsBrowserDistribution`,

  ```sh
  dist=composeApp/build/dist/wasmJs/productionExecutable
  python3 ../site/generate.py --data "$dist/data" --out "$dist/pages"
  python3 ../site/server.py --release "$dist" --preview --port 8090
  ```

  `--preview` also serves the static files the way the Caddy rules below do. Add `?net=cellular` to a
  page to see it as on mobile data (it asks before downloading), `?device=ios` or `?device=android`
  for the store banners. `python3 -m unittest discover -s ../site` runs the tests (with
  `SZDICT_DATA=$dist/data`, the rendering tests too).

**Host setup**, once, right after the first release that has `pages/` is live (until then the
service has nothing to run; and until it is done, new word URLs the app shares do not resolve):

```sh
sudo install -m 0644 ci/szdict-pages.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now szdict-pages
curl -sI http://127.0.0.1:8766/zh-hans/word/%E7%94%B5%E8%84%91/dian4-nao3   # 200
```

Practice sheets (MED-090) also need reportlab and fontTools: `sudo apt install python3-reportlab
python3-fonttools`. Without them the service logs `practice sheets off` and answers 404 for
`…/practice.pdf`; with them it draws each sheet on the first request (about 0.1 s) and keeps it
in `/var/cache/szdict-pages` (the unit's `CacheDirectory`; after changing the unit, reinstall it
as above and `sudo systemctl restart szdict-pages`). With an older unit that lacks `CacheDirectory`
they go to `/var/tmp`, never to `/tmp`: that is memory on the host and counts towards `MemoryMax`.

Then replace the site's routing in `/etc/caddy/Caddyfile` (the `@spa` rewrite, the word preview
rules and the `try_files`/`file_server` lines) with one `route` block, which runs in the order
written. Keep the global options, `encode`, the `@aasa` content type and the existing headers
(`Cache-Control: no-cache` for every response; the word page service sets its own):

```caddyfile
route {
	# Never served by their own names: the pages folder and the renderer's code.
	@hidden path /pages /pages/* /_renderer /_renderer/* /_hl /_hl/*
	error @hidden 404

	# The app opens only when asked (GLB-113): a route that has a page, asked with ?app, is the app
	# shell ("Web app", a page handing over, the installed app's start URL).
	@handover {
		query app=*
		path_regexp ^/(|zh|yue|zh/hsk|zh/hsk/[1-7]|reading|ocr|privacy|(zh|yue)/search|(zh|yue)-(hans|hant)/word/[^/]+(/[^/]+)?|(zh|yue)/word/[0-9a-f]{16}|en/word/[^/]+|(zh|yue)/grammar/[^/]+)/?$
	}
	rewrite @handover /index.html

	# Word pages, headwords without a reading (301 to the word, or a page listing its words),
	# practice sheets (PDF, MED-090), earlier word links (301), English word pages (GLB-116) and
	# grammar lessons (GLB-117): the word page service, which also renders ?hl= itself (GLB-115).
	@words path_regexp ^/((zh|yue)-(hans|hant)/word/[^/]+(/[^/]+)?|(zh|yue)-(hans|hant)/word/[^/]+/[^/]+/practice[.]pdf|(zh|yue)/word/[0-9a-f]{16}|en/word/[^/]+|(zh|yue)/grammar/[^/]+)/?$
	reverse_proxy @words 127.0.0.1:8766 {
		# Holds requests while the service restarts on a new release (about 10 s).
		lb_try_duration 20s
		lb_try_interval 250ms
	}

	# Link preview images: the word preview service, as before.
	@wordImage path_regexp ^/share/word/(zh|yue)/[0-9a-f]{16}[.]png$
	reverse_proxy @wordImage 127.0.0.1:8765

	# The app's search route in Chinese (GLB-115). Rewrites are exclusive, the first match wins, so this
	# stays above @search.
	@hlSearch {
		query hl=zh-Hans hl=zh-Hant
		path_regexp hls ^/(zh|yue)/search/?$
	}
	rewrite @hlSearch /pages/_hl/{query.hl}/{re.hls.1}.html
	# The app's search route without ?app: the mode's home page, which runs the search.
	@search path_regexp search ^/(zh|yue)/search/?$
	rewrite @search /pages/{re.search.1}.html

	# The fixed pages in Chinese (GLB-115): ?hl=zh-Hans|zh-Hant serves their copy in pages/_hl/{lang}/.
	# Only these two values match, so {query.hl} is safe in a path.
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

	# /data/packs/audio-en/* (English clips, GLB-116) is already served from /var/www/szdict/shared;
	# keep that rule before the app-shell fallback below, so a missing clip stays 404 (the page then
	# speaks with the browser's voice) and is never answered with index.html.
	rewrite /privacy /privacy.html
	rewrite / /pages/index.html
	try_files {path} /pages{path}.html /pages{path}/index.html /pages{path}

	# The app's routes without any page are the app shell; every other missing path is the 404 page.
	@appOnly path_regexp ^/(settings|voice|yue/hsk(/[1-7])?|(zh|yue)/hsk/more|(zh|yue)/radicals(/[0-9]{1,3})?|(zh|yue)/history)/?$
	rewrite @appOnly /index.html
	file_server {
		precompressed br gzip
	}
}
handle_errors 404 {
	@hl404 query hl=zh-Hans hl=zh-Hant
	rewrite @hl404 /pages/_hl/{query.hl}/404.html
	rewrite * /pages/404.html
	file_server {
		precompressed br gzip
	}
}
```

On szdict.com this block stands beside the rules of the releases before it since 2026-12-27: `handle @newPages`
(matcher `file /pages/_hl/zh-Hans/index.html`) holds the block above and applies while `current` is a release that
has these pages, `handle` the earlier rules otherwise. The change-over needs no hand on release day and undoes itself
after a rollback; drop the earlier rules once the new release has settled.

`caddy validate --config /etc/caddy/Caddyfile`, reload, then the next release's `ci/verify-site.sh`
checks the pages and stops warning (run it by hand meanwhile: `sh ci/verify-site.sh https://szdict.com
<dist>`). A change to `site/` reaches the host with the next release; nothing else to install.

### Word link previews

Caddy forwards the PNG image URLs that word pages name in `og:image` to a local Python service
(until the [static pages](#static-pages) are set up on the host, it also adds the preview tags to the
app shell for word URLs). The service resolves
`/var/www/szdict/current` once per request, then reads the app shell and dictionary from that release.
It uses Pinyin for Mandarin and Jyutping for Cantonese, with HSK word levels where the dataset
provides them. The same web release and rollback commands switch preview data along with the app.

On the web host, install Python Pillow and the Noto CJK font collection (`python3-pil` and
`fonts-noto-cjk` on Debian or Ubuntu; the images use its Regular and Bold collections). From a checkout at the version being installed, run:

```sh
for file in app/tools/word-preview.py \
  pipeline/szdict/__init__.py pipeline/szdict/enc.py pipeline/szdict/roman.py \
  pipeline/data/pinyin_syllables.txt \
  app/composeApp/src/commonMain/composeResources/font/source_sans_3_regular.otf \
  app/composeApp/src/commonMain/composeResources/font/source_sans_3_medium.otf \
  app/composeApp/src/commonMain/composeResources/font/source_sans_3_bold.otf
do
  sudo install -D -m 0644 "$file" "/opt/szdict-word-preview/$file"
done
sudo install -m 0644 ci/szdict-word-preview.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now szdict-word-preview
```

Add these lines in the Caddy site’s `route` block, before its static file or app-shell rewrites.
If the fallback is a top-level `try_files`, put it inside the same `route` block after the proxy rule.

```caddyfile
@wordPreview path_regexp wordPreview ^/((zh|yue)/word/[0-9a-f]{16}/?|share/word/(zh|yue)/[0-9a-f]{16}[.]png)$
reverse_proxy @wordPreview 127.0.0.1:8765
```

The szdict.com Caddyfile has no `route` block: its app-shell fallback is a top-level `rewrite @spa /index.html`,
which Caddy runs before `reverse_proxy`. There the two lines above sit at the top level, and the `@spa` matcher
also gets `not path_regexp ^/(zh|yue)/word/[0-9a-f]{16}/?$` so word pages reach the service unrewritten
(set up so on 2026-12-08; previous file `/etc/caddy/Caddyfile.bak-2026-12-08`).

The release workflow deploys only the static release; the service reads each new release's data through
`current` by itself. A change to `word-preview.py` or the files it imports is installed by running the loop
above again and `sudo systemctl restart szdict-word-preview`.

Validate the Caddy configuration and reload it. Check a known word URL for its Open Graph tags
and a successful PNG response at the advertised image URL. The release key can upload and activate
static releases. Installing the service and updating the Caddy configuration require host access.

## iOS

Needs Xcode 26 or later with an iOS simulator runtime (licence accepted: `sudo xcodebuild -license`),
and the one-time setup above — `./gradlew :recognition:fetchIosFrameworks` restores the TensorFlow Lite C runtime
(handwriting) and the ONNX Runtime xcframework (OCR) into `recognition/ios-frameworks/` (the iOS
cinterop tasks run it too). Voice needs no download at build time: iOS downloads its speech models
per language when the user asks (`VOICE-095`). No CocoaPods, no Swift packages.

```bash
cd app
./gradlew :composeApp:compileKotlinIosSimulatorArm64 :composeApp:compileKotlinIosArm64   # Kotlin only
xcrun simctl list devices available        # pick a simulator; `xcrun simctl boot <udid>`
xcodebuild -project iosApp/SZDict.xcodeproj -scheme SZDict -configuration Debug -sdk iphonesimulator \
  -destination 'id=<udid>' -derivedDataPath iosApp/build CODE_SIGNING_ALLOWED=NO build
xcrun simctl install <udid> iosApp/build/Build/Products/Debug-iphonesimulator/SZDict.app
xcrun simctl launch <udid> com.szdict.app
xcrun simctl openurl <udid> 'szdict://zh/word/…'      # any route of the route table, as under https://szdict.com/
```

Or open `iosApp/SZDict.xcodeproj` in Xcode and run the `SZDict` scheme (Apple-silicon simulators;
a device needs a signing team, and the Associated Domains entitlement for Universal Links).

- **Project.** `iosApp/SZDict.xcodeproj` is written by hand. Its first build phase
  (`iosApp/build-kotlin.sh`) runs `./gradlew :composeApp:embedAndSignAppleFrameworkForXcode`, which
  builds the static `ComposeApp` framework and stages the bundle assets. Identity, version and
  linker settings are in `iosApp/Config.xcconfig`; `MARKETING_VERSION` / `CURRENT_PROJECT_VERSION`
  mirror `appVersionName` in `gradle.properties`.
- **Native libraries.** Kotlin calls TensorFlow Lite and ONNX Runtime through cinterop. The app
  links those static XCFrameworks for handwriting and OCR. Voice uses Apple’s `SpeechAnalyzer`
  through `iosApp/SZDict/SystemSpeech.swift`. Users approve each missing language in Voice.
  iOS installs the model through `AssetInventory`. Changing languages or leaving Voice keeps the
  other downloads running.
- **Assets.** `:composeApp:stageIosAssets` copies the datasets, packs and recorded audio, the
  OpenCC dictionaries, the stroke data and the recognition models into `composeApp/build/ios/assets`.
  Xcode copies that folder into the app as `assets/`. Everything is opened in place and read-only (`IosBundle.kt`); nothing is copied at
  first launch. AVAudioPlayer does not play the pack's Ogg container, so each clip's Opus packets are rewrapped as CAF in memory when it is played (`OggOpusCaf.kt`; nothing is transcoded).
- **Fonts.** Hanzi come from the system cascade (PingFang), which has no glyph for 2,301 of the
  25,451 characters in the datasets and packs (rare ideographs of CJK Extensions B–J and the like;
  `gen3` → 𫖱). Skia's per-glyph fallback on iOS asks only CoreText, and CoreText's cascade never
  offers fonts an app registers or hands to Compose (it answers with LastResort's "?" box), so the
  glyphs go into the interface font itself:
  `uv run --no-project --with fonttools --with cffsubr tools/stage-app-fonts.py` writes
  `composeApp/build/ios/fonts/sans-{regular,medium,semibold,bold}.otf` — the Source Sans 3
  resources with those characters added from Plangothic P1/P2 (pinned URLs and SHA-256 shared with
  the Web tool, cache in `build/web/font-cache`), renamed "SZDict Sans" as both licences' reserved
  names require; 1.0 MB each, 2.8 MB more than the resources. `stageIosAssets` bundles them as
  `assets/fonts/` and `IosAppFonts.kt` sets them as the interface family (`LocalPlatformFontFamily`);
  only characters the system lacks are added, so every other hanzi still comes from PingFang.
  Without them the build warns and the app uses the Source Sans resources (rare characters as
  boxes). Which characters the system lacks is recorded in `tools/ios-system-cjk.txt` (the code
  points the iOS 26 cascade draws); after an iOS update, re-record it in a simulator with
  `tools/ios-font-probe.swift` (commands in the file). Characters missing from the recording are
  added, so new dataset characters are never left without a glyph.
- **Icon.** The app and App Store icon is the Icon Composer document `iosApp/SZDict/AppIcon.icon`
  (Liquid Glass; Default, Dark, Clear and Tinted). `./gradlew :composeApp:generateIosAppIcon`
  redraws its layers (`Assets/*.svg`, one per part of each card) from the Android launcher vectors;
  run it when they change (the layers are committed). Its `icon.json` (the two card groups, their
  glass, translucency, blur and shadow, and the Dark colours) is edited in Icon Composer (inside
  Xcode) and left alone by the task, which only checks that every layer it names is drawn. Preview
  any appearance without Xcode's UI with Icon Composer's `ictool` (`--export-image --rendition
  Default|Dark|ClearLight|ClearDark|TintedLight|TintedDark`). Likewise
  `./gradlew :composeApp:generateAppLogo` redraws the shared UI's logo (`ui/kit/AppLogo.kt`, an
  `ImageVector` of the two cards shown in the expanded rail header).
- **Name.** "SZ Dict" where space is tight (home screen), "Shenzhen Dictionary" where there is room;
  深圳词典 / 深圳詞典 always in Chinese (`AppName.kt`, mirrored in `InfoPlist.strings`, the Android
  `app_name` strings and `index.html`; the PWA manifest reads it from `AppName.kt`).
- **Entry points.** `MainViewController.kt` builds the session and exposes what the Swift host
  (`iosApp/SZDict/SZDictApp.swift`) forwards: incoming URLs (`szdict:` scheme and Universal Links,
  through `IncomingRouter`), Home Screen quick actions, and Apple's translation sheet.
- **Widget.** `iosApp/SZDictWidget` is the HSK word-of-the-day WidgetKit extension (SET-060…068),
  built from `iosApp/Widget.xcconfig` and embedded in the app. It does not link `ComposeApp`: it
  reads the staged `<mode>-widget.json` from the app bundle and runs a Swift port of the daily pick.
  The app (`IosWidget.kt`) publishes mode, script, tone colours, theme, palettes and strings to the
  App Group `group.com.szdict.app` and reloads the timelines when they change. The speaker button
  (`iosApp/Shared/PlayWordIntent.swift`, in both targets) is an audio-playback intent the app's
  process performs, hence the `audio` background mode.
