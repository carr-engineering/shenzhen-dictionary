# Pronunciation practice: plan

Design page: https://claude.ai/artifact/5Fs7j67wq2ZSnGhPYPD9jp (private to the user, who will probably adjust it: read it again before building a screen).
Version 3, 2026-12-31. The boards are built from this folder: `node build.mjs <folder> <data.json url> <clips.json url>`. All phone, sideways and tablet boards are the same working app (`app.html`), opened at different places. The scores in them are examples: first a mixed-up sound, then a tone, then clear.

## Version 3: what to build

The page shows four directions (A Speak first, B Stage, C Copybook, D Round of five) and six ways to draw the mouth. **Chosen by Claude, not yet by the user: direction A with the mouth style "Cut-out"** (`plain` in `styles.mjs`). The user reviews the page and may change this. Build A; keep B, C and D out of the app until the user asks for them.

What the user said about version 2:

- **Speaking is the main action.** It must be in view the moment a sheet opens.
- **Transcription full screen is edge to edge**, as it was before the cards: no margins, border or round corners.
- **The "Listening..." line stays**, permanently, under the last transcribed line while the app listens.

How A does that, the same on every practice surface (sound sheet, word card, sentence sheet, sideways, tablet):

1. **Order, always:** picture, one line of text, the word with its tone lines, then a dock. Nothing above the dock pushes it down; if the window is too low, the part above scrolls.
2. **Dock, always in view:** a large microphone in the middle (74 dp, accent colour, "Say 星期" under it), Listen left, Slow (0.5x) right. On a phone on its side: one row, the microphone as a wide button. The microphone is the only filled accent shape on the surface.
3. **The result appears in the same places.** The text line becomes the tip, the picture becomes the right mouth with a dotted line for what was heard (wrong sound) or a large two-line graph (wrong tone), and each character of the word gets its mark. "Say it again" is the same button. The sheet does not change height.
4. **A microphone anywhere else starts at once.** Tapping "Say it" on a word or the microphone on a sentence opens the sheet already recording.
5. **Sound sheet:** 616 of 844 dp, the chart stays visible above it. Tone tabs on top (pinyin and its real curve), tinted in the tone's colour. Drag up to 800 dp for the timing strip, how to say each sound and the lips from the front. Pressing the microphone in the tall sheet brings it back to 616.
6. **Voice screen:** transcript card, below it one card "Practise your pronunciation" with "Start".

The curve of a recording is left out where the pitch was lost (a 4th tone that does not fall, a 2nd that does not rise, a 3rd that stays high): `pack-curves.mjs` leaves out 178 of 1,455, of which 169 are 4th tones whose pitch was followed only through the high start (`xia4`, `bie4`). Draw the usual line of the tone (`tones`) there.

A second character per syllable is shown only if it is common: in the HSK lists or among the 20,000 most frequent entries (喜 yes, 籹 no). Characters outside the basic block come last.

## What the user decided on version 1 (still valid)

- **Word page: option A**, the card under the definitions. No "Show me" button. The card shows the mouth saying the word; when a sound is wrong, it opens by itself with the right sound moving, the dotted line for what was heard, and the tip.
- **One sound (phone):** the chart stays visible on top, the sound is a panel below it. Drag the panel up for the whole page, down to close it; tapping another syllable changes the panel. The big pinyin is the title. On a tablet or computer: chart left, sound right.
- **"Say it in a word" is a card in the page**, not a bar at the bottom.
- **Tones are drawn from real recordings, never as straight lines** (`curves.json`). The learner's line goes over the native one, as in the practice app.
- **Mouth:** a neutral cut through the head as in a biology book. No eye, no skin colours. Small ordinary teeth in the gums, and air that is easy to see.
- The bottom sheet for sentences is good. One sheet serves search, OCR, reading, the user's own sentences and the pairs of tones.

## What the user asked for

- The current best scorer in the Android and iOS app, working on the device.
- A pinyin chart like the CLI one. Each syllable: all tones to hear and practise one by one, one or two common characters per tone, a similar English sound, a score, tips.
- A side view of the mouth that moves in time with the recording. A human face, in the style of the app.
- Tips for the exact mix-up: "we heard ch, move your tongue ...".
- Voice still starts transcribing when it opens. The screen has two cards, transcript and practice: one column upright, one row sideways. The transcript card scrolls and opens to full screen.
- The learner's own sentences.
- Practice on the word page, and on sentences in search, OCR and reading.
- The English card bug (last section).

## Rules that decide the design

1. **Score words, not lone syllables.** Measured on the app's own native recordings: said alone, 172 of 373 third tones and 91 of 295 second tones are judged wrong. In two-character words 79 of 80 tones are right and none is wrong. So a syllable alone is for listening and watching, and the microphone scores it inside a word (`words.json`; 1,224 of 1,324 syllables have one). Where there is none: listen and repeat, no score.
2. **Give a tip only for a part judged wrong.** Unclear says "not quite clear" and offers the example again. No speech means no score. A syllable that was not said is "not said", never 0.
3. **One thing at a time.** Show the worst part of the worst syllable first. Tapping another syllable shows its own.
4. **The heard position is the typical one for that sound.** It is not measured from the learner, so write "what we heard", never "your tongue was here". (The texts in `sounds.json` say "your tongue was too far back". That is a guess from the sound: have the teacher look at it.)
5. **Never colour alone.** Good and wrong also have a check and a cross.
6. **Nothing is stored or sent.** Recordings stay in memory (`VOICE-070`) and are gone when the screen closes. Only results per sound and the typed sentences are kept, on the device.
7. Mandarin only. With Cantonese selected, no practice buttons.

## Files here

| File | What it is |
|---|---|
| `mouth.mjs` | The mouth: positions, which sounds use them, timing (`plan`), one moment (`at`), outlines (`shapes`, `lipsFront`), air (`breath`), and everything to draw in order (`picture`) |
| `styles.mjs` | How the mouth is drawn: `drawAs(style, pose)` gives the layers `[colour, outline, line width or 0, opacity]`, `LOOKS[style]` the colours. The app needs `plain` and `PLAIN_DARK`. `node styles.mjs > styles.html` shows all six |
| `look.mjs` | The lips from the front |
| `curves.json` | Pitch of the recordings as levels 1 to 5, one each 20 ms: `syllables`, `words` (with the stretch of each syllable), `typical` and `spread` (16 steps for a tone alone, "3", or a pair, "3 3") |
| `timings.json` | Per syllable recording, in ms: length, sound start, first voice (or null), sound end; the rest is the scorer's opinion |
| `syllables.json` | One or two characters per syllable and tone: simplified, traditional, meaning, entry id |
| `words.json` | Up to two practice words: simplified, traditional, pinyin, which syllable, meaning, has a recording, HSK level |
| `sounds.json` | Own texts: English anchors, how to say each sound, tones, tone tips, 77 mix-ups |
| `app.html`, `build.mjs`, `pack.mjs` | The design page only |

`syllables.py`, `words.py`, `timings.mjs` and `curves.mjs` make the data again. Check the characters by eye: some traditional forms are rare variants (麻 has 蔴, 期 has 朞) and some meanings are odd.

## Build

**1. Scorer.** From `~/Documents/code/shenzhen-pronunciation`, version `round7a`:
- `python3 android/data.py <folder>` writes much more than is needed. Ship only `model.txt`, `t12cv-fold2.bin` and `t13cv-fold2.bin` (3.9 MB). **Not the .wav files.**
- `android/native/scorer.cpp` has everything except the last part, which is the Android bridge (JNI, class name `engineering.carr.pronunciation.Scorer`). Split it: core, a bridge for our class on Android, a small C header for iOS (cinterop, as in `:recognition`). `-ffast-math -O3`, 16 KB pages.
- Port `Scorer.java` (verdicts, points, table), `Curves.java` and the stop rule of `Recorder.java` to common Kotlin. The tone change rules (你好 is said ní hǎo, 不 and 一) are in `Pinyin.java`: the *spoken* tone comes first in the accepted readings. Readings in sentences come from the word choice already in the app.
- Test: the same recording gives the same numbers in the Kotlin port and in the Java app.
- Nothing of the commercial scorer that was compared may enter this repository or the app.
- Name the base model (XLS-R, Meta, Apache 2.0) on the attribution page.

**2. Microphone.** One owner at a time through `AudioCapture`. Starting a recording pauses the transcript and the sentence playback; leaving practice does not restart the transcript by itself. Permission panels are the ones Voice has. Stop: 0.9 s after the last expected syllable, else after 2.5 s of quiet.

**3. Data.** One JSON file in the app's resources for now, so no new dictionary snapshot is needed. The syllable list and its layout are data, not code (`GLB-010`). `mouth.mjs` positions go in the same file, so that the web can use them later.

**4. Mouth.** Port `mouth.mjs` (positions, timing) and `drawAs("plain", …)` from `styles.mjs` (the drawing; it replaces `picture`) to a Compose `Canvas` (outlines are plain moves, lines and cubic curves). Follow the *playing position of the audio*, not a clock. The mouth moves about 0.2 s before the recording starts, or the consonant is over before anyone sees it. Slow is half speed at the same pitch. The timings were measured on the .ogg recordings: check that the format in the app has no extra silence at the start. With reduced motion: two stills, consonant and vowel. Goal: every frame on the vivo.
- Shown: tongue, lips from the side and the front, jaw, soft palate (open for m, n, ng), air. For b/p, d/t, g/k, j/q, zh/ch, z/c the tongue is the same: say so and show the air instead of a second tongue.

**Tone curves.** `node pack-curves.mjs` writes them in a small form for the app (16 levels per line). Under the learner's line, draw the native line of that very recording: a syllable from `syllables`, a word from `words` between its `at` times. A text without a recording (sentences) gets the `typical` line of the pair it stands in; between two neighbours, go from one pair's line to the other's over the syllable (`native` in `app.html`). Use the *spoken* tone: a 3rd before a 3rd is a 2nd. Holes under 260 ms (a creaking voice) are drawn through. Syllables and words have different scales. The learner's line comes from the scorer's pitch on the learner's own scale (`Curves.java`), so only the shape can be compared, not the height.

**5. Screens,** in this order, each usable by itself:
   1. Voice with two cards. Full screen is a second tap; Back returns to the cards.
   2. Chart and syllable page. On wide windows side by side. The neutral tone gets a fifth button only where it exists (`me` has nothing else).
   3. Result (four states on the design page).
   4. Word page: card under the definitions (option A, decided).
   5. Tones, own sentences.
   6. Sentence button: `SentenceActionButtons` already serves search, OCR, reading and examples, so one more button there reaches all of them. In a sheet, the score replaces the sheet's content and Back returns to the word.

Texts in all three interface languages. The English anchors ("like cheap") are for English speakers: for the Chinese interface show only how to say it.

**6. Specification and tests.** Add the rules to `docs/05-reading-and-input.md` (Voice), `04` (word page) and `08`. Tests: verdict port, every syllable has a mouth plan, every mix-up has a text, the two card layouts, screen reader labels.

## Before a public release

- A trained Mandarin teacher reads `sounds.json` and looks at the mouth positions. They are from general phonetics, not from a clinic or a published drawing.
- The scorer still misses a lot: it finds 57% of tone mistakes, 44% of consonant and 46% of vowel mistakes that teachers marked (one teacher against the others: 64, 66 and 63%). Praise carefully: "That was clear", not "Perfect".
- iPhone and iPad: speed and microphone on a real device.

## Sources

- All Set Learning's wiki asks for attribution and no commercial use, and its robots file shuts out automated readers. Nothing was copied from it. CLI's chart states no terms: ideas only.
- Recordings: audio-cmn, CC BY-SA, already credited in the app.

## Bug: pinyin hidden on English cards

`ui/kit/EnglishCardView.kt`: the selected term gets `SpanStyle(background = palette.hlBg)`. Compose paints that background with the text, over the full line height, while the pinyin is drawn in `drawBehind`, so underneath. Take the background out of the span and draw the highlight as a rounded rectangle at the start of the same `drawBehind`, before the underlines and the pinyin. The English word page uses the same code. Test with pronunciation on, a term selected, light and dark, and a term that wraps.
