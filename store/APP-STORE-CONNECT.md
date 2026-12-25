# App Store Connect: what to fill in

Everything the listing of `com.szdict.app` needs before the first build can be submitted. The release
workflow can submit every build from `main` for review automatically (`ci/appstore-submit.py`), but its
iOS job runs only while the repository variable `APPSTORE_SUBMIT` is `true`. It is off for the first
version, which is uploaded from Xcode's Organizer and submitted by hand (2026-12-08). Once it is on, Apple
refuses a submission until the items below are complete, and the workflow log then names what is
missing. Text is in `store/listing/appstore-en-US/`, screenshots in `store/images/appstore/en-US/`.

The Chinese pages have texts of their own, not translations: they are for people learning English, like their images.
They are in `store/listing/appstore-zh-Hans/` and `appstore-zh-Hant/`, with the same file names, and for Google Play in
`store/listing/zh-Hans/` (Play's zh-CN) and `zh-Hant/` (zh-TW and zh-HK). Texts are pasted by hand: add the language in
App Store Connect (App Information and the version page) or Play Console first, and the next release uploads its images.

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
- Availability: all countries or regions, China mainland included (the app is live and downloadable there).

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

The release workflow uploads them: `ci/appstore-submit.py` compares `store/images/appstore/<locale>/` with
the App Asset Library and uploads only what changed (`ci/store_images.py`). To change one, take the capture
again, commit `store/graphics/captures/` and `store/images/`, and release. A device or size that Apple's API does not
list is a warning in the run, and its images then go up by hand. The order is `order` in `store/graphics/slides.js`.

| Display | Size | Command | Simulator |
| --- | --- | --- | --- |
| iPhone 6.3" (Dynamic Island, medium) | 1206 × 2622 | `store/graphics/capture/ios.sh iphone` | iPhone 17 Pro |
| iPad 13" | 2064 × 2752 | `store/graphics/capture/ios.sh ipad13` | iPad Pro 13-inch (M5) |
| iPhone Duo, outer display | 2034 × 1398 | `store/graphics/capture/ios.sh duo-outer` | iPhone Duo, folded, landscape |
| iPhone Duo, inner display | 2007 × 2853 | `store/graphics/capture/ios.sh duo-inner` | iPhone Duo, open, portrait |

The command builds the Debug app, makes the simulator on its first run, takes the captures with a UI test
(`store/graphics/capture/StoreShotsUITests/`) and renders the images. Add shot names to take only those
(`ios.sh iphone ocr,grammar`). `store/graphics/render.sh [form…]` only renders. `ios.sh <form> widgets` takes the
widget screens: it puts our widgets on the Home Screen (and an iPhone's Lock Screen), removes the other icons from
that page, and gives the widgets short words (`widget_words.py`, in a test copy of the app only). The wallpaper is
Weather, the live sky over Shenzhen, so take these by day there and look at the result: at night it is dark.

The iPhone Duo has a simulator of its own, a second download beside the usual one (`xcrun simctl list runtimes` shows
it as `iOS-27-2-iPhone19-4`); `xcodebuild -downloadPlatform iOS` gets both, 8.3 GB each. No command folds or turns it, and a
UI test cannot either: before each of its two runs use Simulator's Device menu, folded and turned left for
`duo-outer`, open and upright for `duo-inner`. The run stops with a message when the phone is held wrong. Its first
start may report "Data Migration Failed" and works all the same; the script starts it again by itself.

A restart, which a change of language brings too, leaves it folded and upright: fold or turn it again before the next run.

Its widget screens need a hand as well: lock it with Device > Lock, and press Lock once more to wake its Lock Screen,
right before `ios.sh duo-outer widgets` (on the dimmed screen the wallpaper step finds nothing), and take the two
icons out of the dock at the side yourself (touch and hold, Remove from Home Screen). The Home Screen stays upright
when the folded phone is turned, so that picture is stored on its side and the image stands the phone up again. Open
and turned sideways the Home Screen shows two pages at once, other apps included: keep it upright. Once the widgets are
placed, `xcrun simctl io <device> screenshot --display=1` (folded) or `--display=3` (open) takes them in a second.

The HSK image shows two captures, `hsk` and over it `grammar`, so that the English-to-Chinese image (`english`, the word
“book”) fits in the ten. Google Play's images are taken the same way by `store/graphics/capture/android.py <form>`, on an
Android emulator; its header says what it needs. The Android widgets are the Material You ones, which take their colours
from the wallpaper: `widgets` is taken on our dawn sky and `widgets-b` on the blue one (`store/graphics/assets/`), and a
larger device shows its own page in blue with the phone's dawn page over it. Take `phone` first.

Where a screen has room for two panes, the search on the left has the word that is open on the right.

The Debug build has two hooks for the captures: `DemoTranscript` plays a scripted transcript in Voice, since the simulator
has no microphone to transcribe from (`DemoSpeech` in `SystemSpeech.swift`), and `DemoEpochDay` pins the Word of
the Day (`word_day.py` works out the day for 火锅). The status bar shows 12:00; its time needs the ISO form in UTC with fractional
seconds, since an offset showed the iPad's date a day off.

#### Chinese images

`LOCALE=zh-Hans` or `LOCALE=zh-Hant` before `ios.sh`, `android.py` or `render.sh` makes the images for Chinese speakers
who are learning English. They have eight slides of their own (`chinese` in `slides.js`): a big word, the question
someone would ask, and the answer. The folders are named by script, not by country. The App Store uses the same names;
Google Play files its Chinese listings by region, so `ci/store_images.py` sends `zh-Hans` to zh-CN, and `zh-Hant` to zh-TW
and zh-HK. Images go up only for languages whose texts the store page already has; the others are a warning in the run.

The app runs in that language and script, without pinyin and tone colours, and Voice plays an English meeting. The
simulator itself stays in English while the script finds its way through iOS and changes language for the widget screens.
By night, `SKY=33.4484,-112.0740 ios.sh <form> widgets` takes the wallpaper's sky from a place where it is day.

The menu on the photo (`assets/ocr-menu-*.jpg`) is
[Menu of Malt Cafe 2025-11-30 (3)](https://commons.wikimedia.org/wiki/File:Menu_of_Malt_Cafe_2025-11-30_(3).jpg) by Andy Li,
released to the public domain (CC0), cropped.

Every capture is taken at the display's own size, so nothing is cropped. The outer display of the Duo is taken in
landscape: in portrait iOS keeps a status column down its right edge, which cut the app's content off.

The device frames are the iOS Simulator's own artwork, drawn by `store/graphics/tools/frames.swift` from the
local Xcode install into `store/graphics/frames/` (not committed); `render.sh` draws them when they are missing.
Google Play's phone, foldable and tablets are the Android SDK's emulator skins (Pixel 9, Pixel Fold, Pixel Tablet),
drawn the same way by `store/graphics/tools/android_frames.py`. The phone beside the foldable is to scale with it, and
the tablet, white in the SDK, is tinted dark.

Apple takes the Duo's images in fixed sizes only: 1398 × 2034 or 2034 × 1398 for the outer display, 2007 × 2853 or
2853 × 2007 for the inner one. The outer display's are landscape with the text on top, where the phone is largest.
Delete that folder to draw them again after an Xcode update.

### Product page header and search results (iOS 27)

Two creative assets. The release workflow uploads the search results image; the header is uploaded by hand, on the version page or in Asset Library. The header is the wide image at the top
of the product page, above the icon and name. The search results image shows under the app's name in Search.

| Placement | Size | File | Shows |
| --- | --- | --- | --- |
| Product page header | 3840 × 1646 (21:9) | `store/graphics/out/en-US/appstore-art/header-a.png` | The trail sign photo with 为什么 recognised and looked up; "Read the world around you" |
| Search results | 3840 × 2560 (3:2) | `store/images/appstore/en-US/search-banner.jpg` | A wall of iPhones without text, the Lock Screen and Home Screen widgets in the middle |

Leave "Use header asset in search results" off, since each placement has its own image. Neither has
an alpha channel, which Apple refuses. Keep captions, the looked-up word and its card inside Apple's art safe area,
which is centred: 1646 × 661 in the header and 2168 × 1030 in search results. Everything outside it can be cropped
on some devices. `<name>-safe.png` next to each image outlines that area. Check both images in App Store Connect's
Preview, in light and dark, before submitting. The images must not show prices, URLs or other app stores.

`store/graphics/art.html` draws them, along with the variants that were not picked (`header-b` to `-d`,
`search-a` to `-d`, `universal-a` and `-b`). `store/graphics/render-art.sh` renders them all, or only the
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

The Play listing text is `store/listing/en-US/`; images are `store/images/play/<locale>/`. The release workflow uploads the phone and tablet screenshots and `feature.jpg` when they changed; `foldable/` and `desktop/` (Chromebook) go up by hand in Play Console, since Google's API has no type for them. The release workflow uploads every build from `main` to the production track with its "What's new" text; the service account needs the "Release to production" permission.
