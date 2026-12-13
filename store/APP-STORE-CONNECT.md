# App Store Connect: what to fill in

Everything the listing of `com.szdict.app` needs before the first build can be submitted. The release
workflow can submit every build from `main` for review automatically (`ci/appstore-submit.py`), but its
iOS job runs only while the repository variable `APPSTORE_SUBMIT` is `true`. It is off for the first
version, which is uploaded from Xcode's Organizer and submitted by hand (2026-12-08). Once it is on, Apple
refuses a submission until the items below are complete, and the workflow log then names what is
missing. Text is in `store/listing/appstore-en-US/`, screenshots in `store/graphics/out/en-US/`.

## App Information (left column → General → App Information)

| Field | Value |
| --- | --- |
| Name | `Shenzhen Dictionary: Chinese` (`name.txt`) |
| Subtitle | `Mandarin & Cantonese, offline` (`subtitle.txt`) |
| Primary language | English (U.S.) |
| Category | Primary **Reference**, secondary **Education** |
| Content rights | **Yes**, it contains third-party content, and you have the right to use it: CC-CEDICT (CC BY-SA 4.0), CC-Canto (CC BY-SA 3.0), HSK lists, the audio recordings (data.gov.tw, hugolpz/audio-cmn, Jyut.net CC BY-SA 4.0), all credited in Settings → About & Attribution |
| Age rating | See below |
| License agreement | Apple's standard EULA |

### Age rating questionnaire

Answer **None / No** to everything except:

| Question | Answer | Why |
| --- | --- | --- |
| Profanity or crude humor | **Infrequent/Mild** | The dictionary defines vulgar and slang words (CC-CEDICT tags them "vulgar") |
| Unrestricted web access | No | Links open in Safari, not inside the app |
| User-generated content, messaging, chat | No | |
| Parental controls, age assurance | No | |
| Medical or treatment information | No | |
| Gambling, contests, loot boxes | No | |

Apple computes the rating from these answers (expect 9+ or 13+). Answering "None" for profanity
risks a rejection or a later re-rating, since reviewers can find vulgar entries by searching.

## Pricing and Availability

- Price: **Free**.
- Availability: all countries or regions. **China mainland** needs an **ICP filing number** (MIIT
  App filing) entered in App Store Connect before the app can be offered there. Without one,
  untick China mainland for now; Hong Kong, Macao and Taiwan do not need it.

## App Privacy

- Privacy Policy URL: `https://szdict.com/privacy`
- Data collection: **"No, we do not collect data from this app."** The app makes no network requests
  of its own: dictionary data, OCR and the recordings are on the device, speech recognition is
  Apple's on-device model, and "Translate" hands the text to Safari only when the user taps it.
- No tracking; no third-party SDKs that collect data. `SZDict/PrivacyInfo.xcprivacy` already declares
  no collected data and no tracking.

## Version page (iOS App → the version being prepared)

| Field | Value |
| --- | --- |
| Promotional text (170) | `promotional_text.txt` |
| Description (4000) | `description.txt` |
| Keywords (100) | `keywords.txt` — words already in the name and subtitle are indexed anyway and left out |
| Support URL | `https://github.com/carr-engineering/shenzhen-dictionary/issues` (`support_url.txt`) |
| Marketing URL | `https://szdict.com` (`marketing_url.txt`) |
| Copyright | `2026 <your legal name or company>` |
| What's New | Written by the release workflow from the commits (`ci/release-notes.py`); not editable on the first version |
| Version release | **Automatically release this version** (the workflow also sets this) |
| Build | Attached by the workflow |

### Screenshots

Drag these in, in order: `01` to `08`. The Voice capture (`03`) comes from a Debug build with a
scripted transcript (`defaults write com.szdict.app DemoTranscript -bool YES` in the simulator; see
`DemoSpeech` in `SystemSpeech.swift`), since the simulator has no microphone to transcribe from.
The Word of the Day on the search home is pinned to 火锅 with
`defaults write com.szdict.app DemoEpochDay -int 20808` (Debug builds only; the pick for 2026-12-21).
Every capture shows 12:00 in the status bar
(`xcrun simctl status_bar <device> override --time 2026-12-07T04:00:00.000Z`, which shows 12:00 on a Mac set to
UTC+8). The time needs the ISO form with fractional seconds. A `+08:00` offset showed the iPad's date as "Thu".

| Display | Size | Files | Captures |
| --- | --- | --- | --- |
| iPhone 6.3" (Dynamic Island, medium) | 1206 × 2622 | `store/graphics/out/en-US/iphone/NN.png` | done (iPhone 17 simulator) |
| iPad 13" | 2064 × 2752 | `store/graphics/out/en-US/ipad13/NN.png` | done (iPad Pro 13" simulator) |
| iPhone Duo, outer display | 2034 × 1398 | `store/graphics/out/en-US/duo-outer/NN.png` | done (iPhone Duo simulator, folded, landscape) |
| iPhone Duo, inner display | 2007 × 2853 | `store/graphics/out/en-US/duo-inner/NN.png` | done (iPhone Duo simulator, open, portrait) |

Every capture is taken at the display's own size, so nothing is cropped. On the iPhone Duo simulator
`xcrun simctl io <device> screenshot --display=1` captures the outer display and `--display=3` the inner
one; fold or open the device first. Take the outer display in landscape (its natural orientation): in portrait
iOS keeps a status column down its right edge, which cut the app's content off. Take the inner display in
portrait. The first
image of the iPhone and iPad sets also shows the iPhone capture `captures/en-US/iphone/01-hero-b.png` (dark,
多謝 in Cantonese mode); the first iPhone Duo image shows the device folded and open, the other display
showing the sentence (`duo-inner/05-sentence.png`) or the transcript (`duo-outer/03-voice.png`).

The device frames are the iOS Simulator's own artwork, drawn by `store/graphics/tools/frames.swift` from the
local Xcode install into `store/graphics/frames/` (not committed); `render.sh` draws them when they are missing.
Delete that folder to draw them again after an Xcode update.

Rebuild them with `store/graphics/render.sh` after replacing a capture in
`store/graphics/captures/en-US/<form>/`.

### Product page header and search results (iOS 27)

Two creative assets, uploaded on the version page or in Asset Library. The header is the wide image at the top
of the product page, above the icon and name. The search results image shows under the app's name in Search.

| Placement | Size | File | Shows |
| --- | --- | --- | --- |
| Product page header | 3840 × 1646 (21:9) | `store/graphics/out/en-US/appstore-art/header-a.png` | The trail sign photo with 为什么 recognised and looked up; "Read the world around you" |
| Search results | 3840 × 2560 (3:2) | `store/graphics/out/en-US/appstore-art/search-a.png` | Three iPhones: OCR, sentence, entry, each with a two-line label |

Leave "Use header asset in search results" off, since each placement has its own image. Both are PNG without
an alpha channel, which Apple refuses. Keep captions, the looked-up word and its card inside Apple's art safe area,
which is centred: 1646 × 661 in the header and 2168 × 1030 in search results. Everything outside it can be cropped
on some devices. `<name>-safe.png` next to each image outlines that area. Check both images in App Store Connect's
Preview, in light and dark, before submitting. The images must not show prices, URLs or other app stores.

`store/graphics/art.html` draws them, along with the variants that were not picked (`header-b` to `-d`,
`search-b` to `-d`, `universal-a` and `-b`). `store/graphics/render-art.sh` renders them all, or only the
variants it is given.

### App Review Information

| Field | Value |
| --- | --- |
| Sign-in required | **No** |
| Contact | Your name, phone and email |
| Notes | See below |

Notes for the reviewer (paste as is):

> No account or sign-in. Everything works offline.
> To try text recognition: open Camera and point it at any Chinese text, or pick a photo of Chinese text from the library.
> To try live transcription: open Voice and speak Mandarin; the first use asks iOS to download Apple's speech model for the language.
> The app has no in-app purchases, ads or analytics.

## Encryption (export compliance)

Nothing to answer: `Info.plist` sets `ITSAppUsesNonExemptEncryption` to `NO` (the app uses no
encryption beyond what iOS provides), so builds are not held for a compliance question.

## Universal Links

Already live: `https://szdict.com/.well-known/apple-app-site-association` lists
`9HCAA7296L.com.szdict.app` for `/`, `/zh/*`, `/yue/*`, `/reading`, `/ocr`, `/voice`, `/settings`
and `/privacy`, and Apple's CDN serves it. Nothing to set in App Store Connect.

## Google Play (for comparison)

The Play listing text is `store/listing/en-US/`; graphics are `store/graphics/out/en-US/{phone,tablet7,tablet10,foldable,desktop}/` and `feature.png`. The release workflow uploads every build from `main` to the production track with its "What's new" text; the service account needs the "Release to production" permission.
