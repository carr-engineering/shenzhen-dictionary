# 02 — Global Conventions

Shared rules referenced by every feature specification. Feature specs must not restate these; they
reference the ID.

---

## 1. Text, script and characters

`GLB-001` `[MUST]` **Hanzi definition.** A code point is treated as Hanzi if it has the Unicode
property `Unified_Ideograph=Yes` (URO, Ext A, Ext B–J and the twelve unified ideographs inside the
Compatibility Ideographs block) or equals `U+3007` (〇). The set is generated from one pinned Unicode
Character Database version (at least Unicode 17.0, which adds Ext J) and compiled into shared code,
never taken from platform APIs whose Unicode version differs between Android, iOS and the browser.
This exact set governs tappability, segmentation runs, and character indexing everywhere in the app.
Kangxi Radicals (`U+2F00–U+2FDF`) and CJK Compatibility Ideographs (`U+F900–U+FAFF`,
`U+2F800–U+2FA1F`) are folded to their unified ideograph by NFKC in the matching key (`SRCH-010`) and
are then treated as that Hanzi; displayed text keeps the original code point. Dataset keys are
normalised in exactly the same way (`DATA-071`), so a folded query and a folded headword meet.

`GLB-002` `[MUST]` All character iteration, tap-target computation, offsets, and highlight ranges
operate on **code points**, never UTF-16 code units. A supplementary-plane Hanzi is one tappable
unit, and selecting it highlights the whole code point. Offsets exposed across API boundaries are
UTF-16 offsets into the source string for interoperability, but a tap anywhere inside a surrogate
pair normalises to the start of the code point.

`GLB-003` `[MUST]` **Script mode** is `SIMPLIFIED` or `TRADITIONAL`. For any entry, the *headword*
is the simplified or traditional form according to script mode; the *alternate form* is the other one,
shown in muted text beside the headword **only when it differs**.

`GLB-004` `[MUST]` Script mode affects display and grouping only. Search always matches both
simplified and traditional forms regardless of script mode (`SRCH-030`).

`GLB-005` `[MUST]` **Middle-dot normalisation.** `・` (U+30FB), `‧` (U+2027), `·` (U+00B7), `･`,
`•` all normalise to `·` for matching purposes. `马丁·路德·金` and `马丁・路德•金` are the same
headword. Precomputed in the dataset (`DATA-071`).

`GLB-006` `[MUST]` **Full-width and compatibility folding.** Latin letters inside headwords fold
via NFKC for matching: `Ｔ恤` matches `t恤`. Precomputed (`DATA-071`).

`GLB-007` `[MUST]` **ASCII case insensitivity.** Headwords containing Latin letters (`K金`, `AA制`,
`X光`) match case-insensitively in both directions. Handled by a case-folded index column in the
dataset — the app must **not** enumerate case permutations at query time (doing so multiplies
storage reads per keystroke).

`GLB-008` `[MUST]` **Glyph locale and fallback font** (decided: `Q-109`, `Q-117`). Chinese text is rendered with
an explicit language tag so that a device whose locale is Japanese or Korean never shows Japanese or
Korean glyph forms:
- dictionary content (headwords, alternate forms, definitions' Hanzi, examples, passages, HSK cards) is
  tagged by dictionary mode and script: Mandarin + Simplified → `zh-Hans`; Mandarin + Traditional →
  `zh-Hant`; Cantonese + Traditional → `zh-HK`; Cantonese + Simplified → `zh-Hans`. The alternate form
  beside a headword (`GLB-003`) is tagged by its own script with the same mode rule;
- text the user supplies (Reading draft, search field, OCR and voice text) is tagged like dictionary
  content for the current mode and script;
- UI strings are tagged with the active UI language (`GLB-100`).

The tag is set in shared UI code through the text style's locale list, and through `lang` attributes on
HTML pages (`GLB-113`). Fallback fonts differ by platform:
- **Mobile.** Because platform fonts do not cover every Hanzi of `GLB-001` (notably Ext B and beyond),
  the Android and iOS apps bundle one **OFL-licensed rare-character fallback font**, used only after the
  platform's fonts and subset to the Hanzi that occur in the dataset and are not reliably covered by the
  platform fonts. A build check confirms that every Hanzi in the dataset maps to a glyph in either the
  baseline platform fonts or the fallback font. Its size is a line item of `PERF-070`; its licence is
  credited in `SET-040`.
- **Web.** The Web build bundles **no** CJK font. It uses Compose Multiplatform's automatic web font
  fallback, which downloads Noto font subsets from that feature's third-party font host when text needs
  them (`ARCH-005`). The font is fetched when needed, is not part of the offline set (`GLB-035`), and
  its host is allowed by `GLB-090`. Text whose glyphs have not arrived yet renders once they do; start-up
  never waits for the font. The language tags above still select the glyph forms.

`GLB-009` `[MUST]` **Script conversion is a view state.** The Reading passage, the OCR text view and the
voice transcript can be shown converted between Simplified and Traditional with OpenCC (`ARCH-196`;
UI: `TXT-081`…`TXT-084`, `CAM-130`…`CAM-135`, `VOICE-096`). Everywhere:
- **The original is kept.** The converted text is a view of the original, never a replacement: the
  Reading draft, the OCR recognition result and the transcript keep the original text, conversion is
  never written back silently, and `Show original` restores it. The conversion state is held per
  passage while it is on screen; it is not persisted across launches and is never placed in a URL
  (`GLB-112`).
- **Analysis follows the displayed text.** Segmentation, readings (`GLB-121`), tone colours and word
  boundaries (`GLB-066`), word candidates and character stepping (`GLB-058`) run on the text as
  displayed, converted or not. Re-analysis after a toggle follows `GLB-030` (the previous analysis stays
  until the new one is ready) and `GLB-040`. A conversion can change the text's length (phrase
  conversion), so toggling clears the character selection.
- **Both scripts are searchable.** The dataset holds simplified and traditional forms and lookup matches
  both regardless of script mode (`GLB-004`, `SRCH-030`), so the original and the converted text reach the
  same entries; conversion never makes a word unfindable and is never required to look a word up.
- **Independent of script mode.** Converting text never changes script mode (`GLB-003`, `SET-011`), and
  script mode never converts user text by itself; the only default-on conversion is the voice
  transcript's (`VOICE-096`). Converted text is language-tagged per `GLB-008` using the converted text's
  script in place of script mode.

---

## 2. Pronunciation and romanisation

`GLB-010` `[MUST]` The app is **romanisation-agnostic**. It knows only: a per-entry ordered list of
*syllables* (lowercase, toneless, ASCII+`ü`), a parallel list of *tone numbers*, a display string with
diacritics or trailing digits, and a canonical numbered string. It never contains a hard-coded
Mandarin syllable table; the syllable inventory and tone count arrive with the dataset (`DATA-070`).

`GLB-011` `[MUST]` Mandarin mode: display uses tone-marked Pinyin (`nǐ hǎo`), tones `1–5`
(5 = neutral). Cantonese mode: display uses Jyutping with trailing tone digits (`nei5 hou2`),
tones `1–6`. Whether readings are shown at all is governed by `GLB-120`.

`GLB-012` `[MUST]` **Pronunciation input accepts, per mode:** plain toneless (`nihao`, `neihou`),
digit-toned (`ni3hao3`, `nei5hou2`), diacritic-toned Mandarin (`nǐhǎo`), `u:`/`v` as `ü`, apostrophes
and spaces as explicit syllable boundaries, and mixed forms (`ni3 hao`). It also accepts
**abbreviated and mixed-abbreviation input**: any number of syllables, from one to all, may be typed
as an abbreviation (`nh`, `nih`, `nhao` all reach 你好; Jyutping multi-letter initials such as `ng`,
`gw`, `kw` count as abbreviations, as does their first letter). Fuller spellings outrank abbreviated
ones. Parsing rules: `SRCH-040` and `SRCH-050`…`SRCH-054`. Which spellings abbreviate which syllables
is data, not code (`DATA-150`), so the engine stays romanisation-agnostic (`GLB-010`).

**Alternative readings are search keys.** Readings that the source gives as alternatives inside a
definition — CC-CEDICT `also pr. [..]` and `Taiwan pr. [..]`, and CC-Canto `also pr.` Jyutping — are
extracted by the pipeline (`PIPE-079`) and indexed as reading keys exactly like the main reading (full
syllables, toneless, abbreviated / first-letter, `DATA-073`, `DATA-192`), so every input form above
matches them. An entry matched only through an alternative reading ranks after entries matched by their
main reading within the same match class, and its card shows the matched reading with its label
(`also pronounced …` / `Taiwan pronunciation …`) (`SRCH-078`).

`GLB-013` `[MUST]` Uppercase-initial romanisation marks a **proper-noun reading**. This is the single
normative tie position for proper-noun readings, referenced by `SRCH-070`, `SRCH-075`, `TXT-021` and
`ENT-054`: candidates are ordered by match class, then input token cost (abbreviated or literal tokens,
`SRCH-052`), then frequency, then headword length; **only when all of these are equal** does a common reading sort before a proper-noun reading; entry id is the final
tiebreak. Example: CC-CEDICT has 王 `wang2` "king" and 王 `Wang2` "surname Wang". The query `wang2`
matches both as exact matches with equal frequency (frequency is per written form) and equal length,
so 王 wáng "king" comes first and 王 Wáng "surname Wang" second. 黄 `huang2` / `Huang2` behaves the
same way. In Cantonese mode the flag derives from the entry's CC-CEDICT/CC-Canto Pinyin key, because
Jyutping is never capitalised.

`GLB-014` `[MUST]` **Non-Mandarin romanisation inside definitions must not be re-rendered as
Mandarin.** CEDICT prose contains bracketed romanisations for Cantonese (Jyutping), Hokkien
(Tâi-lô/POJ), Teochew, and Wade-Giles. A bracketed reading is converted to tone marks only when the
pipeline has classified it as Pinyin (`DATA-053`); provenance is resolved in the pipeline rather than
re-derived from prose at runtime, and the app renders what the dataset labels. In **Cantonese mode**
(definitions from CC-Canto, with CC-CEDICT senses carried over per `PROD-045`):
1. Jyutping readings inside CC-Canto senses are shown verbatim with tone digits;
2. a reference — a CC-CEDICT reference inside a carried-over CC-CEDICT sense, or a Pleco-style
   reference inside a CC-Canto sense (below) — that resolves to exactly one Cantonese entry shows that
   entry's Jyutping; an unresolved or ambiguous reference keeps its Pinyin tone marks with a
   `Mandarin` label and opens the disambiguation sheet when tapped (`DATA-054`, `ENT-054`);
3. a bare bracketed reading inside a carried-over CC-CEDICT sense stays Pinyin, labelled `Mandarin`.

**CC-Canto reference format** (decided: `Q-108`, from analysis of the pinned release). CC-Canto has no
pipe form, no CEDICT `[pin1]` form and no `{jyutping}` form. The pipeline handles exactly these shapes:
- **Pleco-style references** `H+pīnyīn [H+]` (e.g. `variant of 同tóng [同]`, `M: 个gè [个]`), which occur
  only in lines tagged `# adapted from cc-cedict`. They are matched case-insensitively by
  `(H+)([a-züāáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ']+) \[(H+)\]` (`H` = a Hanzi per `GLB-001`). The Hanzi are given in
  simplified form even under traditional headwords, so the pipeline maps them to traditional through
  CC-CEDICT and resolves the reference on (Hanzi, toneless Pinyin) against the Mandarin senses carried
  in the Cantonese dataset; the result is a `REF` with `romanization = pinyin` rendered by rule 2.
- **Bare Hanzi runs** in CC-Canto's own (non-adapted) senses, quoted or not, become a `REF` only when the
  run exactly equals a headword of the Cantonese dataset in either script; otherwise they stay plain
  `TEXT`. This is narrower than the CC-CEDICT rule (`DATA-052`) because CC-Canto prose uses Hanzi
  freely. A Jyutping in parentheses after such a run is shown verbatim (rule 1).
- **Register brackets** at the end of a CC-Canto definition (`[colloquial]`, `[written and
  colloquial]`, `[written]`) are stripped **before** reference scanning, so they are never read as a
  `[H+]` part, and are stored as register tags whose labels come from the label table (`DATA-060`,
  `PIPE-079`).

The pipeline performs the resolution and reports unresolved counts (`DATA-054`); the app only renders
the labelled segments.

`GLB-015` `[MUST]` **Tone-mark placement** for numbered→marked Pinyin conversion. Conversion is done
mainly by the pipeline (`PIPE-021`, precomputed forms `DATA-010`); the app converts only if it must
echo user input. First turn `u:` or `v` into `ü`, then put the mark on exactly one letter:
1. if the syllable contains `a` or `e`, mark it (`hao3` → hǎo, `mei2` → méi, `xie3` → xiě,
   `lüe4` → lüè);
2. otherwise, if it contains `ou`, mark the `o` (`dou1` → dōu);
3. otherwise, mark the last vowel (`gui4` → guì, `liu2` → liú, `duo1` → duō, `jiong3` → jiǒng,
   `nü3` → nǚ);
4. a syllabic nasal with no vowel (`m`, `n`, `ng`) takes the mark on the `m` or `n` as a combining
   diacritic (`m2` → ḿ, `n3` → ň, `ng2` → ńg).

Tone 5 (neutral) is unmarked (`ma5` → ma). An uppercase initial keeps its case (`Ou1` → Ōu).
Cantonese Jyutping is never converted; it keeps trailing digits (`GLB-011`).

---

## 3. Loading, empty, and error states

`GLB-030` `[MUST]` **Never blank populated content.** When a new request supersedes displayed
content, the previous content stays on screen until the replacement is ready. Applies to search
results on query/side/script/mode change, to the word-candidate sheet on re-selection, to entry
detail on script change (`ENT-092`), to passage re-analysis (`TXT-051`) including after a script
conversion toggle (`GLB-009`), and to the live voice transcript as it updates.

`GLB-031` `[MUST]` **Shape-matched skeletons for first loads.** A first load with no prior content
shows a skeleton whose block sizes approximate the real content (entry detail: `ENT-018`;
HSK: `HSK-063`). Never a bare centred spinner on a full screen except where explicitly specified
(image decode: `CAM-040`; OCR in progress: `CAM-050`).

`GLB-032` `[MUST]` A skeleton keeps its navigation affordances live (back / close work while the
content loads).

`GLB-033` `[MUST]` **Progress for in-place refresh.** A surface that already shows content and is
being refreshed in place (word-candidate sheet re-selection `TXT-042`, search results being replaced,
entry re-fetch after a script change) may show an indeterminate 2 dp linear bar along its top edge,
never an overlay. The bar appears only if the refresh is still running **150 ms** after it started,
so fast refreshes never flash it; once shown it stays visible for at least **300 ms** so it never
flickers. It is never used for first loads, which show skeletons (`GLB-031`).

`GLB-034` `[MUST]` **Error text is inline, human, and actionable**, placed where the content would
have been, and prefixed with the operation: e.g. `Unable to load entry`, `Unable to search`,
`Unable to load word choices`, `Unable to analyze text`, `Unable to recognize text`. If the
underlying failure has a message, it is appended after a colon. A failed feature must leave the app
in a **recoverable, non-busy** state — retrying the same gesture must be possible with no restart.

`GLB-035` `[MUST]` **Graceful asset absence.** On mobile every asset family is installed with the app
(`PROD-070`) **except the voice model**, so for those families "absent" only means that no data exists
for this item (no recording, no stroke order, no examples): the corresponding control is disabled or
the section is omitted. Missing data never produces an error message, never blocks the entry from
rendering, and never removes the entry's core content.

Three cases have a **download or loading state** instead:
- **Voice model on mobile** (`VOICE-095`). Play builds receive it as an on-demand Play Asset Delivery
  pack; the direct APK bundles it; iOS uses the system's on-device speech models, which iOS downloads
  per language through Speech `AssetInventory`. While the model is missing, the Subtitles destination
  shows its download state (size where the platform reports it, progress, retry) in place of the
  transcript; every other destination works normally.
- **Web OCR model** (`ARCH-197`, `DATA-196`). The browser uses the same PP-OCR ONNX models as Android and iOS
  with ONNX Runtime Web (~31 MB combined, uncompressed). The model and runtime set is downloaded from `szdict.com` on the **first use of OCR**, then
  stored for offline use alongside the dataset. It is versioned by a manifest (model version + SHA-256):
  when online, opening OCR checks the manifest and downloads the model again **only when its version
  changed**, otherwise nothing is downloaded; offline, the stored model is used. While no model is
  stored, the OCR destination shows its download state (size, progress, retry) in place of recognition,
  and its capture and input controls stay usable so the image is recognised once the model arrives; a
  failed or impossible download (offline before the first download) follows `GLB-034` on OCR only.
  Every other destination works normally. Android and iOS bundle the models.
- **Web.** The Web PWA stores exactly four things for offline use: the app shell (code); the dataset;
  once downloaded, the versioned OCR model (above); and, once the Parts section of the DICT tab has first loaded
  them, the decomposition data together with the stroke graphics
  it uses (`ENT-120`…, `DATA-191`), stored persistently and versioned with the dataset. The dataset is kept current by changesets (`ARCH-145`). Every other Web asset
  (handwriting model, abbreviation/combination data, audio, stroke data not stored with the decomposition data,
  examples) is fetched from `szdict.com` when needed, kept in the browser cache, and not guaranteed
  offline. The CJK font is likewise fetched when needed
  and not guaranteed offline, but by Compose's web font fallback from its own host (`GLB-008`). A feature that needs a fetched
  model (handwriting, combinations) shows an inline loading state on that feature while everything else
  keeps working, and a failed fetch follows `GLB-034`. Per-item media (a recording, stroke order,
  examples) behave as absent while pending or unavailable, without an error; a missing recording is
  spoken by TTS (`MED-011`).

`GLB-036` `[MUST]` **Empty vs no-result are different.** "Empty" = no query yet, and shows guidance
plus discovery content (`SRCH-110`). "No result" = a query that matched nothing, and shows a single
centred neutral message (`SRCH-113`).

---

## 4. Concurrency, cancellation, and staleness

`GLB-040` `[MUST]` **Latest-only for every user-driven async operation.** Each operation family
(search, combination decoding `SRCH-060`…, word-candidate lookup, entry detail, passage analysis,
OCR, handwriting recognition `HW-001`…, voice transcription and live re-segmentation `VOICE-001`…,
script detection and conversion (`GLB-009`), HSK load, audio playback, TTS) maintains a
monotonically increasing request generation. A completed
result is applied **only if** its generation is still current *and* the state it was computed for
(query, script, mode, side, passage identity and its conversion state, route identity, stroke set,
live utterance) still
matches. Cancellation alone is never treated as sufficient — a non-cooperative in-flight operation
must not be able to overwrite newer state when it finally returns.

`GLB-041` `[MUST]` **Conflate, don't queue.** While one search is executing, additional inputs
collapse to the single newest request. Rapidly typing then backspacing ten characters must complete
exactly one search — the last one. The same applies to handwriting recognition (one pending
recognition per stroke set) and to re-segmentation of the live voice utterance.

`GLB-042` `[MUST]` **Blank queries bypass any coalescing delay.** When the query becomes blank (field
cleared, last character deleted), the empty state (`SRCH-110`) is applied in the same frame, skipping
any coalescing window (`GLB-043`); every pending or in-flight non-blank search is superseded
(`GLB-041`), so stale results never flash. Example: with an 80 ms window, typing `ni` and then
clearing the field shows the empty-state content at once, and the searches for `n` and `ni` are
discarded.

`GLB-043` `[SHOULD]` No artificial input debounce by default. The target is that a query is cheap
enough to run per keystroke (`PERF-020`). A **coalescing window** W may exist for benchmarking and
low-end device tuning:
- trailing-edge debounce of W ms, W in `0–100`, default `0`; each keystroke restarts the timer;
- maximum wait `2×W` from the first pending keystroke, so continuous typing still updates results;
- never applied to blank queries (`GLB-042`), paste, the restored last query, side/script/mode
  changes, IME composition commit, or a committed handwriting candidate — these run immediately;
- set only from the developer screen or build configuration, never a user setting;
- traced as `dict.coalescing` (`PERF-100`);
- with W = 0, conflation (`GLB-041`) still guarantees that only the latest search completes.

`GLB-044` `[MUST]` **Data-context generation.** Replacing or reloading the dataset (mode switch, or the
Web PWA swapping in a dataset updated by a changeset, `ARCH-145`) bumps a data generation counter that
invalidates every outstanding request, every cached derived model, and every identifier that is only
meaningful within one dataset (notably passage ids and entry ids). Stale identifiers must never be
dereferenced against a new dataset; anything that must survive the swap keys on the natural key
(`DATA-212`). Opening a route in a mode other than the persisted one (`GLB-110`) is **not** a mode
switch and bumps nothing: it opens that mode's dataset alongside the current one, and each route's
identifiers are only ever dereferenced against the dataset of that route's own mode. Auxiliary data becoming available later (on Web the handwriting model,
abbreviation/combination data or the OCR model, `GLB-035`; on mobile the voice pack, `VOICE-095`) does
not bump the generation; it re-runs the current request so the new results appear.

`GLB-045` `[MUST]` Long-running queries must be **cancellable at the storage layer**, not merely at
the coroutine/promise layer, so that abandoning a query stops the underlying scan.

`GLB-046` `[MUST]` No dictionary work on the UI thread. All lookup, ranking, hydration, segmentation,
tokenisation, combination (lattice) decoding, handwriting recognition, OCR, speech decoding and
transcript re-segmentation, script detection and conversion (`GLB-009`), and model building happen off
the main thread. Only rendering and state
diffing happen on it.

---

## 5. State preservation

`GLB-050` `[MUST]` Within a session (including rotation and process recreation from a saved state
bundle), the following survive:
- active primary destination;
- the entry-detail stack: each route's identity, its dictionary mode (`GLB-110`), its selected tab, its header collapse fraction, and
  each tab's independent scroll position;
- the search query, search side, and each result page's own scroll position (`SRCH-180`…);
- the current input method (keyboard or handwriting, `SET-019`) and whether the handwriting sheet
  is visible;
- the OCR destination's state (live feed or reviewed capture, and its recognition result,
  `CAM-006`…`CAM-009`);
- the reading draft text and its analysis;
- the script-conversion state of the Reading passage, the OCR text and the voice transcript (`GLB-009`).

`GLB-051` `[MUST]` Route-scoped saved state is keyed by a **unique per-visit route key**, not by
entry id. Opening the same word twice at different stack depths yields independent scroll/tab state.

`GLB-052` `[MUST]` Popping a route releases its saved state. Pushing a nested route must not dispose
the parent's saved state.

---

## 6. Interaction conventions

`GLB-055` `[MUST]` **One-tap-one-selection.** Tapping a Chinese character selects exactly that
character; any prior selection is cleared. There is no multi-select.

`GLB-056` `[MUST]` **Long press = text selection.** Long-pressing definitions, headwords,
pronunciation, and example sentences enters native text selection and must **not** activate the
link/tap behaviour of the pressed span. A normal tap on a link still follows it.

`GLB-057` `[MUST]` **Word disambiguation.** A character selection opens non-modal word choices in
a resizable bottom sheet below 760 dp or a draggable floating window from 760 dp for all input methods.
Mouse hover previews the ranked candidates alongside the pinned choices. A second tap on the same
character closes the choices, with repeat taps at OCR overlaps advancing through the matches (`CAM-065`).
Opening word choices hides the handwriting sheet and dismissing them restores it (`HW-001`).
See `TXT-040`…`TXT-047`.

`GLB-058` `[MUST]` **Character stepping.** Where a selection sits inside a known text (search
passage, reading passage, voice transcript, example sentence, OCR line), the sheet header offers
previous/next controls. They move the selection to the nearest character in that direction that is
**covered by a word**: the character is a dictionary word on its own, or forms a word together with
neighbouring characters (its word candidates are non-empty). Whitespace, punctuation, Latin, digits,
emoji and uncovered Hanzi are skipped. A control is disabled when no covered character exists in its
direction. Coverage is computed once per analysed passage (for example as a bitset), not per step.
Tapping an uncovered character directly is still allowed (`TXT-022`, `TXT-023`). In the camera image
view, stepping also pans the image to centre the newly selected glyph. Step latency: `PERF-050`.

`GLB-059` `[MUST]` **Focus discipline.** Leaving the search field to open an entry drops field focus
so neither the soft keyboard nor the handwriting sheet reopens when returning. Clearing the query
with the clear button re-focuses the field and re-shows the current input method (soft keyboard or
handwriting sheet). The primary navigation hides while the soft keyboard **or the handwriting sheet**
is visible (`HW-001`…).

---

## 7. Visual design tokens

`GLB-060` `[SHOULD]` Palette (light / dark):

| Token | Light | Dark | Use |
|-------|-------|------|-----|
| `bg` | `#FAF7F1` | `#17140F` | screen background |
| `bgSoft` | `#F2EEE5` | `#242019` | inert rows, skeleton blocks, segmented track |
| `panel` | `#FFFDF8` | `#1E1A14` | cards, sheets, bars |
| `fg` | `#221F1A` | `#EAE4D8` | primary text |
| `muted` | `#6D675C` | `#A69E8F` | secondary text, labels |
| `border` | `#DDD6C8` | `#3C362B` | hairline borders, dividers, baselines |
| `accent` | `#A53A2B` | `#D87969` | seal red: links, active segment, play buttons |
| `accentSoft` | `#F3E4DF` | `#3B1F19` | pill/expander wash |
| `onAccent` | `#FFFFFF` | `#1B0E0B` | text on accent |
| `highlight` | `#F4E9C8` | `#332205` | selected character background, in-sentence match |
| `indigoGray` | `#5A6478` | `#97A0B4` | secondary accent |

`GLB-061` `[SHOULD]` Word-boundary underline shades: `segA = #1E6FD0` at 25% / 35% alpha, `segB` at
7% / 13% alpha, alternating per word.

`GLB-062` `[SHOULD]` Corner radii: 4 / 8 / 10 / 12 / 16 dp (extraSmall…extraLarge). Cards use 10 dp,
the floating search surface 16 dp, pills fully rounded.

`GLB-063` `[SHOULD]` Mandarin tone colours (light / dark): T1 `#B3382C`/`#E0685A`,
T2 `#8D5E10`/`#D99C2E`, T3 `#2E7439`/`#63AC70`, T4 `#2B5F9E`/`#6F9FD6`,
T5 (neutral) `#6A665F`/`#9C968B`.

`GLB-064` `[MUST]` Cantonese mode requires **six** tone colours. Recommended: reuse T1–T4 for
Jyutping 1–4, add T5 `#7A5A24`/`#C49A4E` and T6 `#5A6478`/`#97A0B4`. The palette must be indexed by
tone number with a safe fallback for out-of-range values.

`GLB-065` `[SHOULD]` HSK level colours 1–7 (light): `#2E7439`, `#1D796E`, `#2B5F9E`, `#5D4D9C`,
`#9C3F74`, `#B3382C`, `#7A5A24`; dark: `#63AC70`, `#4FAB9E`, `#6F9FD6`, `#9688CE`, `#C677A2`,
`#E0685A`, `#C49A4E`. Matching paper tints for card backgrounds (light): `#EDF3E8`, `#E8F2EE`,
`#E9EFF5`, `#EEEBF4`, `#F5EAF0`, `#F7EBE7`, `#F4EEE1`; dark: `#1E2A1B`, `#182A26`, `#1A222D`,
`#221E2E`, `#2C1D26`, `#2E1B17`, `#2A2417`.

`GLB-068` `[SHOULD]` Decomposition part colours `part1`…`part3` (`ENT-128`), chosen to stay distinct
from the tone colours: light `#1E6FD0`, `#C27C0E`, `#2E8B57`; dark `#6FA8F0`, `#E0A84A`, `#5FBF88`. Each
meets at least 3:1 contrast against `surface` in its theme (`GLB-086`), and a part is never identified
by colour alone — its row also carries a position tag (`ENT-129`).

`GLB-066` `[MUST]` **Tone colouring is applied only when it can be applied correctly**: the
character count and the syllable count must match exactly, otherwise the text renders in its normal
colour. Never partially colour a mismatched pair. Tone colouring is independent of pronunciation
visibility: when readings are hidden (`GLB-120`) the characters keep their tone colours if tone
colouring is on.

**Where tone colours and word boundaries apply.** Tone colouring (`tone_colors`) and word-boundary
underlines (`show_boundaries`, `GLB-061`; both `SET-010`) apply to every analysed passage — Reading
passages, the Search passage card, the OCR text view and the voice transcript — and equally to converted
text (`GLB-009`), where they follow the segmentation of the displayed text. Neither is removed or
weakened on any of these surfaces; each setting switches its effect everywhere at once.

`GLB-069` `[SHOULD]` **A new theme or app language fades in.** Choosing one in Settings (`SET-018`,
`SET-020`) crossfades the whole app from the old look to the new in 400 ms. The choice is applied once,
underneath a picture of the old screen that fades out and takes no input; if no picture can be taken,
the change is immediate. The fade starts once the new look is drawn and does not skip ahead after a
late frame. Android's widget refresh and per-app language write wait until it is over (the language is
written at once if the app stops first). On Android the activity handles locale changes itself
(`configChanges="locale|layoutDirection"`): a restart would cut the fade off.

`GLB-067` `[SHOULD]` Content is constrained to a maximum readable width (~900 dp) and centred on
wide viewports; in two-pane layouts the limit applies per pane (`GLB-125`). The word-candidate sheet
caps at ~720 dp. Settings and its pages scroll from the whole width of the window, also beside the pane (user decision 2026-12-27).

Use multiples of 4 dp for fixed layout spacing. Use 4 dp within tightly related content, 8 dp
between cards and controls, 12 dp for compact insets, 16 dp for standard pane and card insets,
and 24 or 32 dp between larger groups. Count a shared component's outer padding toward the visible
gap. Borders, dividers, and system insets use their own measurements.

---

## 8. Edge-to-edge and system UI

`GLB-070` `[MUST]` The app draws edge-to-edge. System bars are transparent; their icon contrast
follows the resolved theme. On Android the system's navigation-bar contrast is switched off
(`isNavigationBarContrastEnforced = false`), so no translucent scrim is drawn behind the
three-button bar, which some systems otherwise add in light mode only.
The app sets this up itself (`drawEdgeToEdge`), without the bar colour setters that Android 15 deprecated and Google Play
warns about.

`GLB-071` `[MUST]` Content scrolls **beneath** the status bar; a top-aligned vertical gradient scrim
from `bg` to transparent (status-bar height + 12 dp) keeps it legible. No opaque top strip. Over an open
book `bg` is that of the chosen page colour (`SET-040`). Every page has a scrim of its own, which slides with it. At the sides, where a page keeps
clear of a camera or a navigation bar (a phone in landscape), its colour goes on to the edge of the screen.

`GLB-072` `[MUST]` Lists apply top content padding equal to the status-bar inset plus the height of
any floating header, and bottom padding equal to the bottom safe inset plus 16–24 dp, so first and
last items are fully reachable.

`GLB-073` `[MUST]` The soft keyboard inset is consumed by the scaffold so the focused field and the
list above it remain visible; the primary navigation hides while the keyboard is up. The handwriting
sheet is treated exactly like the soft keyboard: its visible height is the bottom inset, and the
primary navigation hides while it is visible (`HW-001`…).

`GLB-074` `[MUST]` Floating headers (search control, HSK level selector, camera result header) are
translucent (~88% `bg`) with a bottom-only gradient shadow that fades in only when the content behind
them can scroll up. The camera result header (`CAM-061`), the entry page's chip rows and a grammar
lesson's app bar (`ENT-160`) are translucent without a shadow. So is the top of the word sheet and of the
floating word window (`TXT-040`), in `panel`: the word list scrolls beneath it (user decision 2026-12-29).

`GLB-076` `[MUST]` An entry's loading skeleton appears only when loading takes longer than 150 ms;
an entry ready sooner appears at once, without a cross-fade. Fades between screens (destination
changes, route transitions, an entry's loading to ready change) fade each screen as one image, so
layered pieces (a card on the page, a screen over the one it replaces) never show through each other.

`GLB-077` `[MUST]` A screen fully covered by a route over the whole window is not drawn while the
route is settled (arrived and not leaving), so the screen looks exactly as it did. It stays composed, so its
state and scroll are kept. A page shown in the detail host stays opaque, so neither the side pane's
placeholder nor an entry leaving beneath it ever shows through.

`GLB-079` `[MUST]` A short notice (`… saved in …`, `Turn up the volume to hear this`) stands at the bottom of the window and covers
nothing that can be tapped there: it is above the navigation bar, the keyboard, the handwriting sheet, and the microphone or the
answer buttons of a page (`Modifier.underNotices`) (user decision 2027-01-03).

---

## 9. Accessibility

`GLB-080` `[MUST]` Every icon-only control has a descriptive label: `Play pronunciation`,
`Stop sentence playback`, `Clear search`, `Paste clipboard into search`, `Previous character`,
`Next character`, `Close word options`, `Back`, `Close detail`, `Take photo`, `Flash` (the flash menu button, its state the current mode: `Flash off` / `Flash auto` / `Flash on` / `Flashlight`),
`Save photo`, the OCR image inputs (`Use camera`, `Choose file`, `CAM-130`…`CAM-135`), the input-method button (`Switch to handwriting` / `Switch to
keyboard`, naming the mode a tap switches to), `Close handwriting`, `Undo stroke`,
`Clear handwriting`, the pronunciation toggle (`Hide pronunciation` / `Show pronunciation`, also
exposed as a toggle state), the voice control (`Start listening` / `Stop listening`), and the
script-conversion split button (`GLB-009`): its main action is labelled by what a tap does
(`Convert to Traditional` / `Convert to Simplified`, then `Show original` once converted) and its menu
part `Conversion options`. Drag and drop and paste of an image on the OCR screen have no dedicated
control and so no label; a successful drop or paste is announced to assistive technology (e.g.
`Image dropped` / `Image pasted`) (`CAM-130`…`CAM-135`).
Each of these controls also shows its label as a standard Material 3 plain tooltip on pointer hover, on keyboard focus and on long-press; the tooltip adds no second announcement.
On the web tooltips, dialogs and menus are drawn inside the page (`AppDialog`, `AppAlertDialog`, `AppMenu`), not as popups: Compose for Web (1.11.1) shows screen readers only the layer opened last, and the page beneath stays gone after it closes. A dialog or menu holds the keyboard focus until Escape, a choice or a click outside closes it, and gives it back to the control that opened it.

`GLB-081` `[MUST]` The touch area of an interactive target is at least 48×48 dp. A control may be drawn
at 40 dp, or smaller for compact pills and chips, when nothing else claims the space around it: Compose
extends the touch area of a small target to 48 dp, so neighbours need 8 dp between them. The camera shutter is 72 dp.

`GLB-082` `[MUST]` Text scales with the platform font-size setting (on Web the browser's default font size) times the app's own
text size (`SET-027`). Headwords, definitions, and
pronunciation must remain readable and must wrap rather than clip at the largest supported scale, 200%.
Labels in the navigation bars stop growing earlier, and one-line labels that share a width (tabs, segments) grow as far as
there is room. The breakpoints of the side-by-side panes and the wide rail count larger text as a narrower window.
Long headwords (CC-CEDICT contains headwords up to 19 characters) step down one type size above 8
characters and wrap across lines.

`GLB-083` `[MUST]` Colour is never the only carrier of meaning. Tone colouring is decorative and
off-switchable; word boundaries are conveyed by underlines (not colour alone) and are
off-switchable; matched vs unmatched spans differ in both colour and, for unmatched runs, an explicit
`NO MATCH` label.

`GLB-084` `[MUST]` A screen reader must be able to reach every result card, read headword +
pronunciation + definitions as one coherent label, and activate it. A passage is the
whole text followed by one named button per word (per character where no word covers it), never one
opaque blob; the word's sheet steps to its other characters. With a keyboard the passage is one Tab
stop: the arrow keys, Home and End move between words, Enter or Space opens the word. Every link inside
other text (example sentences, definitions, lessons) is a named button too, except that the English
words of a definition are actions of the paragraph where the platform offers them. When pronunciation is hidden, the
reading is omitted from these labels (`GLB-122`).

`GLB-085` `[SHOULD]` Respect the platform reduce-motion setting: route transitions, sheet motion,
pulse animations, and the stroke animation reduce to cross-fades or static states.

`GLB-126` `[MUST]` **A swipe that scrolled a sheet's content never moves the sheet**, neither with the rest of the
drag once the top is reached nor with the speed of the flick. Pulling the content down moves or closes the sheet only
in a swipe that begins with the content at its top; the handle always does. This holds for every bottom sheet, the word
sheet (`TXT-040`) included (user decision 2026-12-29).

`GLB-086` `[SHOULD]` Contrast: body and label text meets WCAG AA against its background in both
themes. The light tone colours, the light HSK level colours and the accent on its soft background meet AA
(4.5:1) as well, because readings are drawn in them at 12 sp. The tone colours also meet it on `highlight` and `accentSoft`,
which mark a word or character inside coloured text.

`GLB-087` `[MUST]` Whatever holds the keyboard focus has a 2 dp outline in the accent colour (at least
3:1 against the page). It shows only while the person moves with the keyboard, never after a click.

---

## 10. Analytics, logging, diagnostics

`GLB-090` `[MUST]` **No telemetry.** The app contains no analytics, telemetry or crash-reporting SDK
of its own and makes no network request except those listed in `PROD-071`. Nothing may transmit
queries, OCR text, clipboard content, images, audio, transcripts or handwriting. Performance traces
(`GLB-091`, `ARCH-170`, `PERF-100`) are local only. Network use per platform:
- **Android:** no build declares the `INTERNET` permission (`ARCH-104`…`ARCH-107`), so third-party SDK
  telemetry cannot leave the device either. In Play builds the voice pack is downloaded by the Play
  Store (Play Asset Delivery), not by the app; the Play flavour carries only the foreground-service
  permissions that delivery library merges (`ARCH-107`). The direct APK bundles the voice model.
- **iOS:** the app makes no network request of its own; the speech models Voice uses are system assets
  that the operating system downloads from Apple's servers when the user asks (`VOICE-095`).
- **Web:** the app fetches from exactly two hosts: `szdict.com` — the app shell, the dataset manifest
  and changesets (`ARCH-145`), the OCR model manifest and the OCR model (`GLB-035`, `ARCH-197`), and
  assets fetched when needed (`GLB-035`) — and the **third-party font
  host** used by Compose Multiplatform's automatic web font fallback, for Noto font subsets only
  (`GLB-008`, `ARCH-005`; decided: `Q-117`). Font requests name only font files and carry no user data,
  though the subsets requested reflect which Unicode ranges appear on screen. No other third-party host
  is contacted. OCR runs in the browser: images and recognised text never leave the device, and the
  camera is used through the browser's own permission prompt.

`GLB-091` `[SHOULD]` Structured, named performance trace sections must be emitted around: query
classification, storage read, hydration, ranking, variant grouping, combination decoding,
segmentation, state emission, HSK model build, handwriting recognition, speech decoding, and the
input→first-frame span. Names and use: `PERF-100`.

`GLB-092` `[MUST]` Diagnostic logging must never log clipboard text, OCR text, image bytes,
handwriting strokes, audio, voice transcripts, Reading drafts, converted text (`GLB-009`), or file
URIs (or dropped/pasted file names) beyond scheme/authority.

---

## 11. UI languages

`GLB-100` `[MUST]` **UI strings** are provided in exactly three languages, identified by script
subtag: English (`en`), Simplified Chinese (`zh-Hans`) and Traditional Chinese (`zh-Hant`). Resources
live in Android `values/`, `values-b+zh+Hans/`, `values-b+zh+Hant/`; iOS `en.lproj`, `zh-Hans.lproj`,
`zh-Hant.lproj`; on Web the document's `lang` attribute is set to the active UI language. Quoted UI
copy in these specifications is the English source text of a string key; every user-visible label
(navigation labels, HSK part-of-speech labels, error texts, accessibility labels) has all three
translations. Note-kind and domain/register-tag labels are data, not string keys: they come from the
dataset's label table (`DATA-060`, built by `PIPE-079`), which carries the `en`, `zh-Hans` and
`zh-Hant` copy for each label and is selected by the active UI language. The UI language is **independent** of dictionary mode, script mode and dictionary
content: it never changes definitions, readings or which form is the headword.

`GLB-101` `[MUST]` **Locale mapping and fallback.** With the `System` setting (`GLB-102`) the app
takes the first supported match from the platform's preferred languages (Web: `navigator.languages`):
`zh-Hans`, `zh-CN`, `zh-SG`, `zh-MY` and bare `zh` → `zh-Hans`; `zh-Hant`, `zh-TW`, `zh-HK`, `zh-MO` →
`zh-Hant`; any other language → `en`. A string missing in a Chinese locale falls back to English, never
to a key name or an empty label.

`GLB-102` `[MUST]` **App language setting.** Settings offers `App language` with `System`, `English`,
`简体中文`, `繁體中文` (each language named in itself), persisted as `ui_language` (`SET-018`). On
Android 13+ and iOS it uses the platform's per-app language mechanism so the choice also appears in
system settings; older Android versions and Web apply it in-app. Changing it takes effect immediately
and does not change dictionary mode or script mode.

`GLB-103` `[MUST]` **Locale stripping at build time.** No other locale ships. Android:
`androidResources { localeFilters += listOf("en", "b+zh+Hans", "b+zh+Hant"); generateLocaleConfig =
true }` (with `unqualifiedResLocale=en` in `res/resources.properties`), so translations bundled by
libraries are removed and the generated locale config lists only these three. iOS:
`CFBundleLocalizations` = `en`, `zh-Hans`, `zh-Hant`, and only those `.lproj` folders are bundled. Web
ships only these three string tables. CI checks the shipped locale list of each build (`REL-030`).

---

## 12. Routes and deep links

`GLB-110` `[MUST]` **One route table** is shared by the apps and the Web build at `https://szdict.com`
(decided: `Q-107`, `Q-118`). The app's in-app navigation, Web URLs, App Links and Universal Links
(`GLB-111`), widget (`SET-064`) and launcher-shortcut deep links all resolve through it. `{mode}` is the
dictionary mode as a path segment: `zh` (Mandarin) or `yue` (Cantonese).

| Route | Opens | Platforms |
|-------|-------|-----------|
| `/{mode}` | Search, empty state (`SRCH-110`), in that mode | all |
| `/{mode}/search?q=…` | Search with that query, in that mode (a `&side=en\|zh` of older links is ignored, `SRCH-027`) | all |
| `/{mode}-{script}/word/{headword}/{reading}` | The word: Search with its entry pushed on the detail stack, or Search for the headword when it names several (see **Word URLs** below). On Web, also the indexable word page (`GLB-113`) | all |
| `/{mode}-{script}/word/{headword}` | Search for the headword (a word URL without its reading, typed or shortened by hand). On Web, the page answers `301` to the word when the headword is one word in that script, else lists its words (`GLB-113`) | all |
| `/{mode}/word/{natural-key}` | Search with that entry pushed on the detail stack; natural key per `DATA-014` / `DATA-212`, from that mode's dataset. Written only by the widget (`SET-064`); links of earlier releases keep working, and on Web the page answers `301` to the entry's word URL | all |
| `/en/word/{headword}` | Search with the English page of that headword pushed (`ENT-154`); the same in both modes, so it carries no mode. On Web, also the indexable English word page | all |
| `/{mode}/grammar/{slug}-{id}` | HSK, the grammar of the lesson's level (or the lessons outside HSK), with that lesson pushed (`GLB-117`), its words in that mode. On Web, also the indexable lesson page | all |
| `/{mode}/hsk`, `/{mode}/hsk/{level}`, `/{mode}/hsk/more` | HSK, optionally at level 1–7 or at the grammar lessons outside HSK (`HSK-104`), in that mode | all |
| `/{mode}/radicals`, `/{mode}/radicals/{number}` | The radicals (`RAD-001`), optionally with the characters of radical 1–214 (`RAD-010`), in that mode. On Web these have no static page: the address is the app itself | all |
| `/{mode}/history` | The search history (`HIST-001`), in that mode; on Web the address is the app itself, and it never names a search | all |
| `/` | Search, empty state, in the persisted mode | all |
| `/reading` | Reading (empty draft) | all |
| `/ocr` | OCR destination in its initial input state (`CAM-006`; camera feed with the pick-image button at every width, `CAM-130`…`CAM-135`) | all |
| `/voice` | Subtitles destination | mobile |
| `/settings` | Settings (pushed from Search, `SET-005`) | all |
| `/privacy` | Privacy policy (`GLB-114`, `SET-090`) | all |
| `/credits` | Data sources and libraries, a static page (`GLB-113`) | Web |

**Mode rule.** A route carries the mode segment **if and only if the URL itself names dictionary
content** — a query, an entry, an HSK level or a radical, plus the empty Search screen that shows mode-specific
discovery content. Routes that name only a destination or page (`/`, `/reading`, `/ocr`, `/voice`,
`/settings`, `/privacy`) carry no mode segment and use the user's persisted dictionary mode (`SET-010`); their content (a
draft, a capture, a transcript) is never in the URL (`GLB-112`).

**Mode links are route-scoped** (decided: `Q-118`). The mode segment selects the mode of the content
the link opens, **never** the user's preference:
- Opening a mode-prefixed route — from a web link, an App Link or Universal Link (`GLB-111`), the widget
  (`SET-064`), a launcher shortcut or in-app navigation — never changes the persisted dictionary mode.
  When the route's mode differs from the persisted one, opening it is **not** a mode switch: it does not
  re-run the user's search, rebuild a passage analysis or clear the stack (`PROD-043`), and bumps no
  data generation (`GLB-044`).
- **Every route records its mode.** A word route pushes the entry onto the Search
  detail stack as a route in the link's mode; routes pushed from it (reference taps, entries opened from
  its examples or its word-candidate sheets) inherit that mode. Popping back past it, or leaving the
  stack (switching destination, `PROD-055`), returns to screens in the persisted mode.
- `/{mode}`, `/{mode}/search?…`, `/{mode}/hsk[/{level}]` and `/{mode}/radicals[/{number}]` in a mode other than the persisted one show
  Search, HSK or the radicals in the link's mode. The screen keeps that mode while it stays open (further queries or
  level changes on it use the link's mode) and indicates that it differs from the persisted mode.
  Switching destination, going back past it (`PROD-056`) or a cold start returns that destination to
  the persisted mode with its own saved state (`SET-013`).
- The in-app mode switch shows and sets the **persisted** mode. Choosing a different mode is a real mode
  change (`PROD-043`), which also ends every link-mode screen; choosing the mode that is already
  persisted changes no setting and only returns a link-mode Search or HSK screen to that mode.
- `zh` and `yue` word routes are different entries in different datasets; a word is looked
  up only in the dataset of the route's mode. If that dataset is not yet stored (Web stores a mode's
  dataset on its first use, `DATA-215`), it is fetched as on first use of that mode; the persisted
  mode's dataset is fetched only when a screen in that mode needs it.
- The app writes only canonical URLs: the URL of a mode-scoped screen always carries **that screen's**
  mode (the link's mode on a link-mode screen, otherwise the persisted mode), `/` is replaced by
  `/{persisted mode}` once Search is shown, and a real mode change on a mode-scoped screen replaces the
  current history entry with the same route under the new mode. On Web each history entry keeps its
  own mode, so back and forward show each screen in the mode of its URL.

**Word URLs** (decided 2026-12-13). A word in one script is its headword plus its reading, so a word
URL names the script it is written in: `{mode}-{script}` is `zh-hans`, `zh-hant`, `yue-hant` or
`yue-hans`, `{headword}` is the headword in that script (percent-encoded UTF-8) and `{reading}` the
mode's canonical reading as a slug: syllables joined by `-`, tone numbers kept, `ü` (`u:`) written `v`,
every other character than ASCII letters and digits dropped, case kept (`Wang2` is the surname,
`wang2` the word), `_` for an empty reading. Example: `/zh-hans/word/电脑/dian4-nao3`.
- **Written in the viewer's script.** The address bar and the share action carry the word in the
  sharer's script mode (`SET-011`).
- **Opened in the viewer's script.** When the URL names exactly one entry of the route's mode, that entry
  opens, shown in the viewer's own script mode. When it names several (`/zh-hans/word/干/gan1` is 乾 and
  other Traditional words) or none, Search opens with the headword as its query, where the viewer picks
  the word. Opening a link never changes the viewer's script mode (`PROD-044`, `GLB-003`).
- No other route carries the script: it is a viewer preference.

On Web, browser history mirrors the destination, the query and the entry-detail stack: switching
destination and pushing an entry add history entries, query edits replace the current entry (no entry
per keystroke), and browser back follows `PROD-056`.

`GLB-111` `[MUST]` **App Links and Universal Links.** The installed app opens `https://szdict.com`
links for every route in `GLB-110` that the platform offers, and for no other path, so the
`/.well-known/` files, `robots.txt`, sitemaps and static assets always stay on the web.
- **Android:** an intent filter with `android:autoVerify="true"` for the host, with
  `android:pathPrefix` entries `/zh/`, `/yue/`, `/zh-hans/`, `/zh-hant/`, `/yue-hant/`, `/yue-hans/` and
  `android:path` entries for `/`, `/zh`,
  `/yue`, `/reading`, `/ocr`, `/voice`, `/settings` and `/privacy`; verified by `/.well-known/assetlinks.json`
  listing the certificate fingerprint of the single signing key shared by the Play and direct-APK
  builds (decided: `Q-113`).
- **iOS:** the Associated Domains entitlement `applinks:szdict.com`, verified by
  `/.well-known/apple-app-site-association`, served as JSON over HTTPS without redirects, whose
  `components` list the same patterns (`/`, `/zh`, `/zh/*`, `/yue`, `/yue/*`, `/zh-hans/word/*`,
  `/zh-hant/word/*`, `/yue-hant/word/*`, `/yue-hans/word/*`, `/reading`, `/ocr`, `/voice`, `/settings`,
  `/privacy`).

An incoming link follows the mode rule of `GLB-110`: it shows its content in the link's mode for that
route only and never changes the persisted dictionary mode. Verification is done by the operating
system, so it needs no `INTERNET` permission in the app. Both
files are deployed with the Web build (`REL-040`). Without the app installed, the same link opens the
Web build — for a word route, the word page of `GLB-113`.

`GLB-112` `[MUST]` **Fallback and no content in URLs.** An unknown route, a malformed parameter, an
unknown natural key or word, or a route to a destination the platform does not offer (`/voice` on Web — the
only such case; it exists on Android and iOS, and `/ocr` exists on every platform) falls back to Search without an error page; an unknown path under a valid
mode segment falls back to that mode's Search (`/{mode}`, route-scoped per `GLB-110`), anything else to
`/`.
Passage text, the reading draft, OCR text, voice transcripts, handwriting and clipboard content are
**never** placed in a URL; `q` is written only for a query typed by keyboard or handwriting, and is
omitted when the query is pasted or is classified as a passage (`isSentence`, `SRCH-035`). Inside the
running Web app the URL changes through the History API only (no request is made). Outside the running
app, `szdict.com` serves the static page of a route that has one (`GLB-113`, `GLB-114`) and the app
shell for the others; it does not log requests or query strings (`GLB-090`).

`GLB-113` `[MUST]` **Static pages (Web, SEO).** A first visit to `szdict.com` gets an HTML page that
paints at once and that search engines can index; the app (a canvas) takes over when the visitor
needs it. The pages are a separate, deliberately small renderer, not a second UI: they show content
to read, and every feature stays in the app. Architecture: `ARCH-146`.
- **Pages.** The home pages (`/` in Mandarin, `/yue`), `/reading`, `/ocr`, `/zh/hsk` and
  `/zh/hsk/{level}`, `/credits`, one page per word at its word URL (`GLB-110`), for every word of
  both datasets, one page per English headword of the English pack (`GLB-116`), and one per
  grammar lesson (`GLB-117`). `/privacy` is `GLB-114`. A headword URL without its reading answers `301` to its word,
  or lists the words written that way (one card each, `noindex`) when several readings share it.
  `/{mode}/search?q=` is that mode's home page, with the query in its search field and the
  button that runs it in the web app. Only routes without any page (`/settings`, `/voice`, `/yue/hsk`) are the app shell; any other
  unknown path is the 404 page.
- **One page, one scroll.** No app bars or menus: everything on a page is reached by scrolling, in the
  order of the app's screen (approved mock, 2026-12-09). A word page has the header (headword in the
  page's script with the other form, reading, audio, HSK level and part of speech), senses, examples
  (5 shown in one column, 6 in two; a button shows the rest), notes, Parts (each character's Made of
  and Appears in), stroke order (animated from the stroke data, no practice) and related words. A
  headword and reading shared by several entries is one page listing each entry. The HSK overview has
  the level cards with their character walls, a search over the lists (no dictionary download needed)
  and each level's word and character lists (HSK 3.0, 2026 update; a word counts at every level it
  belongs to). Every page ends with the features section (Reading, OCR, HSK, handwriting and voice)
  and the footer `Shenzhen Dictionary 2026 · Entries from …` with a link to `/credits`. "Words up to
  HSK N" counts each word once, however many of levels 1–N list it.
- **Language and canonical.** `<html lang>` is the page's interface language (`GLB-115`); Chinese spans
  are tagged per `GLB-008` (`zh-Hans`, `zh-Hant`, `yue-Hant`, …) and English `en`. A word page in the
  mode's default script (`PROD-044`) is canonical. A word page in the other script is canonical too
  when its headword differs or names other entries; when the headword is the same in both scripts it
  names the default-script page as canonical. The `hreflang` alternates and the canonical URL of each
  interface language follow `GLB-115`. A page loaded by a visitor whose script mode is the other one
  replaces itself with the alternate page when there is one (keeping `?hl=`). Each word page carries
  schema.org `DefinedTerm` JSON-LD.
- **Script switch.** Word pages, headword pages and the home pages show `简 Simplified | 繁 Traditional`
  beside the logo, marking the page's script. On a word page it opens the same word in the other
  script; on a home page it switches the words shown in place. The choice is saved as the visitor's
  script setting for that mode (`szdict.setting.script.*`), which the Web app reads too.
- **Sitemaps.** `/sitemap.xml` is a sitemap index listing gzipped sitemaps of at most 50,000 canonical
  URLs each, generated per release (the fixed pages in all three interface languages; word pages in
  English, their Chinese-interface versions reached through `hreflang`; the English pages of
  `GLB-116`); `robots.txt` names it and disallows `/zh/search` and
  `/yue/search`. App-shell responses are not indexed.
- **Unknown words** return HTTP 404 with the 404 page (a link to Search), never an empty `200`. A
  natural-key word route of an earlier release answers `301` to the entry's word URL.
- **Store banner.** On iOS a banner offers the App Store app, on Android the Google Play app; closing it
  is remembered in local storage (no cookie, `GLB-090`). It is never shown in the installed Web app.
- **Storing the app ahead.** Search, Reading and OCR run in the web app and need the offline dataset
  (`ARCH-145`); there is no server mode. A page stores the dictionary and the app's code on its own only
  when the connection is not metered: Wi-Fi, Ethernet, or a desktop browser that reports no connection
  type; never with Save-Data on, on cellular, or on a phone that reports nothing (all of iOS). A small
  mark shows its progress, and the page stays as it is when it is done.
- **Into the app: only when the visitor asks** (decided 2026-12-29). A page never opens the app by
  itself when a download ends or on a reload. Every link that opens it says "web app" and carries the
  arrow ↗: "Open web app" in the header and in the card above the footer, "Search “…” in the web app" in
  the panel under the search field, and the buttons of Reading, OCR, English words and lessons. The size
  of the first download stands beside them, in bytes of the transfer, until it is stored. The app opens
  at the page's place (the same URL with `?app=1` is the app shell) and downloads what is missing.
- **The start page.** While the app opens it shows the logo, the name and a short moving bar. During the
  first download it shows the progress in MB, the Word of the Day as a card (`/word-of-the-day.json`,
  written with the pages) and a link back to the page the visitor came from; it stays until the
  dictionary is open. When the download stops it says so and offers to try again; what was downloaded
  is kept.
- **Once they have used it, visitors stay in the app.** A visitor who has opened the app in this browser
  and whose dictionary for the mode is stored gets the app on every app route, as do the installed Web
  app (start URL `/?app=1`) and a reload of a tab where the app is open. This does not depend on the
  service worker alone: when it is missing (its install was cut off, or the browser removed it), the
  static page itself opens the app before it is shown. An English word page and a grammar lesson stay
  static until their pack (`packs/english.db`, `packs/grammar.db`) is stored too, so a complete page is
  never replaced by an empty one. Search engines and first visits never get the shell. Where the native
  app is installed, links open it through App Links / Universal Links (`GLB-111`).
- **Privacy.** No third-party requests, cookies, analytics or request logs (`GLB-090`).

`GLB-115` `[MUST]` **Interface language of the static pages** (decided 2026-12-20). The pages of
`GLB-113` and `GLB-116` exist in the three interface languages of `GLB-100` — English, Simplified
Chinese, Traditional Chinese. Only interface text changes; dictionary content keeps its language.
- **One URL per language.** The page's path with `?hl=zh-Hans` or `?hl=zh-Hant`; no parameter is
  English. The server renders the asked language; nothing depends on `Accept-Language`, cookies or
  redirects, so every language version can be crawled. Same-site links on a page carry its `hl`.
- **Declared.** Each page names itself (in its language) as canonical and lists its versions as
  `<link rel="alternate" hreflang="en|zh-Hans|zh-Hant|x-default">` (`x-default` = English). A word
  written differently in the two scripts forms one set: English on the mode's default-script page,
  Simplified Chinese on the Simplified page, Traditional Chinese on the Traditional page; the other
  combinations name the member of their language as canonical, and the English page of the other
  script stays canonical on its own without alternates.
- **Chosen for the visitor, switched in place.** A header switch (English · 简体中文 · 繁體中文)
  changes every label at once without reloading, updates `<html lang>`, the URL (`?hl=`, replacing
  the history entry) and remembers the choice in local storage (`szdict.ui.lang`, no cookie,
  `GLB-090`). Without `hl` in the URL the page applies the remembered choice, else the browser's first
  English or Chinese language (`zh-TW`, `zh-HK`, `zh-MO`, `zh-Hant` → Traditional; other `zh` →
  Simplified), else English — in place, without a redirect.
- **Wording.** The app's own strings where it has them (`深圳词典`, `每日一词`, `笔顺` …).

`GLB-116` `[MUST]` **English word pages** (decided 2026-12-20). Each headword of the English → Chinese
pack (`packs/english.db`, ECDICT) has a page at `/en/word/{headword}`: the headword exactly as the pack
spells it, percent-encoded UTF-8 (a space is `%20`, case kept: `/en/word/seat%20belt`,
`/en/word/Marcus`), so the segment decodes back to `en.word`. Another spelling with the same lookup
key (`Seat-Belt`) or an inflected form that is not a headword itself (`apples`) answers `301` to the
headword's URL; anything else is the 404 page. With `?app` the URL is the app shell (handover).
- **Content.** The headword; IPA between slashes; a play button for the recorded clip
  (`/data/packs/audio-en/{slug[:2]}/{slug}.ogg`, slug per `contract/SCHEMA.md`) that falls back to the
  browser's speech synthesis (`en-US`) when the clip is missing; the frequency badge (Top 1k / 5k /
  20k); for an inflected form, the line "Past tense and past participle of bank" linking to the lemma;
  the translation lines numbered, each part-of-speech or field marker as a small outlined label
  (Noun, Transitive verb, Medicine, Internet …, in the interface language) and each Chinese term as
  its own link to a search for that term in the app — never a guessed entry; the inflections, linked
  when they are headwords; "Open in the app".
- **Sitemaps** list the first 50,000 headwords of the pack's usefulness order (`en.id`).

`GLB-117` `[MUST]` **Grammar lesson pages** (decided 2026-12-23). Each lesson of `packs/grammar.db` has a
page at `/{mode}/grammar/{slug}-{id}`. The six-character id alone names the lesson; the slug is its title for
people and search engines, so any other slug, or the bare id, answers `301` to the current URL. An unknown
id is the 404 page; with `?app` the URL is the app shell.
- **Content**, in the order of the app's screen (`ENT-161`): title, HSK levels, patterns, explanation,
  examples, the HSK points it teaches, related lessons, source and licence, "Open in the app". Example
  sentences are spoken by the browser's voice (`zh-CN`).
- **Modes.** The lesson is the same text in both; under `/yue` its words, related lessons and "Open in the
  app" stay in Cantonese. The `/zh` page is the canonical one of the two.
- **One URL for both scripts.** The lessons are English text around Chinese examples, so the page is
  written in Simplified and carries the Traditional text with it; its Simplified / Traditional switch
  changes the Chinese in place. The choice is remembered in local storage; before one is made the app's
  script setting applies, then the interface language (Traditional under `/yue`). Each mode keeps its own choice.
- **Lists.** `/zh/hsk/{level}#grammar` lists the level's points (`HSK-101`), and a word page of either
  mode has the Grammar section of `ENT-127`. Sitemaps list every lesson once, under `/zh`.

`GLB-114` `[MUST]` **Privacy policy route.** There is exactly one privacy policy, at the route `/privacy`
(`GLB-110`), with the same content in the apps and at `https://szdict.com/privacy`. Content: `SET-090`;
architecture: `ARCH-199`.
- **Bundled.** The apps and the Web app shell bundle the policy text in `en`, `zh-Hans` and `zh-Hant`, so
  it opens offline and makes no network request. Inside the app it is a screen pushed like Settings, in
  the active UI language (`GLB-100`), opened from Settings (`Privacy policy`), from the about /
  attribution area (`SET-040`) and by the `/privacy` route or link (`GLB-111`).
- **On the website.** Requested outside the running Web app, `/privacy` is served as a static HTML page
  built from the same source text and deployed with the Web build (`REL-040`), readable without
  loading the app shell and suitable as the store-listing privacy URL. It contains the three languages, each tagged with its
  `lang` (`GLB-008`), with in-page links between them, and makes no third-party requests, cookies or
  analytics (`GLB-090`). It is indexable and declares itself canonical.
- **One source.** The bundled and published texts come from one source file per language, so they cannot
  diverge within a release; a policy change ships with the next app and Web release.

---

## 13. Pronunciation visibility

`GLB-120` `[MUST]` **Global pronunciation toggle.** One persisted setting, `show_pronunciation`
(`SET-017`, default shown, `PROD-012`), shows or hides readings for **all** Hanzi in the app. A
toggle button for it appears on Search, Reading, Voice, the entry header and HSK; every button
reflects and changes the same state. When hidden, no reading is shown on result cards and compact
rows, the word-candidate sheet, the entry header, HSK cards, readings inside definitions (reading and
reference segments, `DATA-050`; the Hanzi stay) or passages (`GLB-121`). Hidden readings keep their
space reserved, so switching the toggle never moves the layout. There is no per-item reveal. Tone
colours (`GLB-066`) and audio controls are unaffected, and pronunciation **input** is unaffected:
romanised queries still work and the search field shows what the user typed.

`GLB-121` `[MUST]` **Interlinear (ruby) readings for passages.** Passages in Reading, the Search passage
card, the voice transcript and the OCR text view render the reading above each Hanzi, taken from the entry chosen by
segmentation (`TXT-034`, `TXT-035`): one syllable per character when the counts match, otherwise the
word's reading centred over the word. Tone colours follow `GLB-066`. Hanzi not covered by any word
get no reading. The ruby line keeps its height when pronunciation is hidden (`GLB-120`).

`GLB-122` `[MUST]` **Screen readers.** When pronunciation is hidden, accessibility labels omit the
reading (`GLB-084`), so the toggle also works for self-testing with TalkBack or VoiceOver; the toggle
announces its state. When shown, a character's or word's label includes its reading.

---

## 14. Window size

`GLB-125` `[MUST]` **List-detail layout.** At a window width of at least **760 dp** (Web: 760 CSS px;
the long edge of a modern phone in landscape) Search and Reading use a two-pane list-detail layout (HSK and Radicals: `GLB-127`): the list or
passage on one side, the top entry-detail route on the other. Below 760 the layout is single-pane and
entry detail is pushed full screen. Window width is used, not screen width, so split screen and
resized browser windows switch accordingly. The panes share the area evenly up to 600 dp each and
stay centred on wider windows. Word choices follow the same width breakpoint (`TXT-040`). `PROD-054`, `ENT-015`,
`ENT-019`, `SRCH-096` and `ARCH-051` reference this rule.

`GLB-127` `[MUST]` **List pages** (HSK, Radicals, the characters of a radical; user decision 2027-01-02). They are routes of the
detail stack. Below 760 dp they cover the window like a word. From 760 dp a list has the whole width beside the rail, up to
1200 dp, with as many columns as fit, until something is opened from it; then the list and what was opened share the width as
in `GLB-125`, and closing it gives the list the whole width again. A radical opened from the radicals stands beside them, and takes their
place when one of its characters is opened. When the list gives up columns, the item that is open stays in view. Another choice in the
list replaces the one before it; the list stays. Back goes one step; the list keeps its place while the session lasts.
Turning the device or resizing the window keeps the tab and the place in the list, whichever pane the page is in.
