# 05 — Reading and Input (Text Analysis, Camera/OCR, Handwriting, Voice)

## Text Analysis, Segmentation and Reading

This document owns the **shared** text-analysis engine behaviour (segmentation, span candidates, the
shared lattice decoder, the word-candidate sheet, interactive passage rendering including interlinear
readings) used by Search, Reading, OCR, Voice and Entry Detail, plus the Reading destination itself,
the OCR destination, handwriting input and voice transcription.

---

### 1. Segmentation

`TXT-010` `[MUST]` Analysing a text produces an ordered list of **segments**, each with a start
offset, a length, and the canonical reading of the entry chosen for it (used for tone colouring and
interlinear readings).

`TXT-011` `[MUST]` Segmentation operates on **runs**. In `HANZI` mode a run is a maximal sequence of
Hanzi; in `FULL` mode a run is a maximal sequence of non-whitespace characters. Search's Chinese side
uses `FULL` for every Hanzi or mixed query (so punctuation and Latin inside a pasted query
participate, `SRCH-033`), never `HANZI`; Reading, OCR and Voice use `HANZI` (so surrounding prose and
English words are skipped).

`TXT-018` `[MUST]` **Foreign words are atomic** (`FULL` mode). A *foreign word* is a maximal run of
Latin letters and digits — after the folding of `SRCH-010` step 1, so full-width forms and Latin
letters with diacritics count — in which the joiners `'`, `’`, `-`, `.` and `_` stay only when they
stand directly between two letters or digits (`don't`, `Wi-Fi`, `3.5`, `e-mail`; `a--b` is two words
and two hyphens). Whitespace separates foreign words (`hello world` is two). No dictionary span —
segmentation edge (lattice `TXT-012`/`TXT-026`, unigram DAG and greedy `TXT-013` alike), span
candidate (`TXT-020`) or sub-span (`SRCH-034`) — may start or end strictly inside a foreign word, so
`iPhone` is never read as `iP` + `hone`, while a headword covering the word whole still matches
(`T恤`, `B超`, `卡拉OK`, `AA制`, `3C`). An unmatched foreign word is one unknown unit, scored once with the
unknown-character penalty, and becomes one unmatched segment. `HANZI`-mode runs hold no foreign words.

`TXT-012` `[MUST]` **With frequency data (preferred): a DAG maximum-likelihood segmentation.**
Scanning the run right-to-left, `score[i] = max over lengths L of (logProb(word) + score[i+L])`, where
`logProb(word) = ln(freq(word)) - ln(totalFreq)` for words present in the dictionary,
`ln(1) - ln(totalFreq)` for dictionary words with no frequency entry, and a fixed penalty of `-20.0`
for a single unknown character. A **Unicode-only character entry** (`is_unihan`, `DATA-190`,
`SRCH-079`) counts as a matched single-character word with the **lowest score**: it is scored with
the same `-20.0` as an unknown character, so it never displaces a CC-CEDICT, CC-Canto or supplement
word and the segmentation of its neighbours is unchanged, but the character becomes a matched
segment (covered, `TXT-020`) instead of "no match". Ties prefer the **longer** word. Only lengths up to `maxWordLen` are
considered, where `maxWordLen` is the dataset's `max_word_len` metadata value (`DATA-004`) — the
segmentation window, which may be shorter than the longest headword. Longer headwords are still
found by Search but are never produced by segmentation or span enumeration.

When the dataset carries a bigram model (`has_bigram_model`, `DATA-155`), passage segmentation
`[SHOULD]` instead use the shared lattice decoder (`TXT-026`) with `k = 1` over the character
lattice, scoring with the bigram and unigram tables (`DATA-152`…`DATA-154`) and the same
unknown-character penalty, which also scores a Unicode-only character entry (it has no
language-model word id). Without the bigram model the unigram DAG above applies.

`TXT-013` `[MUST]` **Without frequency data: greedy longest-match**, left to right, lengths from
`maxWordLen` (`DATA-004`) down to 2, falling back to a single character (a matched segment when the
character has an entry, Unicode-only entries included).

The two strategies differ observably and both must be supported: `我们研究生命科学` segments as
`我们 / 研究 / 生命 / 科学` with frequency data, and as `我们 / 研究生 / 命 / 科学` with greedy
longest-match.

`TXT-014` `[MUST]` Segmentation must be **bounded and batched**: all candidate substrings of a run are
looked up in a small number of batched queries, not one query per candidate. Rationale: on the
reference data a 100-character passage generated about 2,400 individual lookups and a 500-character
passage about 12,600, against 2 batched queries in either case.

`TXT-015` `[MUST]` A passage longer than a defined limit is segmented in chunks at natural boundaries
(punctuation, then whitespace, then a hard cap) so no single operation exceeds the frame budget.
Recommended chunk: 400 characters.

`TXT-016` `[MUST]` Re-analysing the same text in the same mode and data generation yields an
equivalent analysis (same segments, same span candidates). An analysis produced against a previous
data generation (`GLB-044`) is never used to answer lookups against the current one. How analyses
are identified and cached is an architecture concern (`ARCH-070`, `ARCH-072`).

`TXT-017` `[SHOULD]` The analysed passage itself (an immutable value) should be passed across layers
rather than an opaque engine-side id, removing a whole class of staleness bugs.
*(Architecture note — `ARCH-070`.)*

---

### 2. Span candidates (what a tapped character can mean)

`TXT-020` `[MUST]` Tapping index `i` in a passage produces every dictionary word that **covers** `i`:
for every start `s` in `[max(runStart, i - (maxWordLen - 1)), i]` and every length `L` such that
`s + L > i` and `s + L <= runEnd` and `L <= maxWordLen` (`maxWordLen` as in `TXT-012`), the substring
`[s, s+L)` if it is a dictionary headword and, in `FULL` mode, starts and ends outside any foreign
word (`TXT-018`). Unicode-only character entries (`DATA-190`) are headwords
for this purpose, so such a character is covered: tappable with candidates, and included in stepping
(`TXT-033`). Among candidates they sort after dictionary entries at the same span (`SRCH-079`). A
character is **covered** when this set is non-empty.

`TXT-021` `[MUST]` Candidate ordering:
1. the **default** candidate first — the segment the segmenter actually chose for this position;
2. then longer spans before shorter; the entries of the chosen segment itself by their probability in the
   sentence (`TXT-027`), where it has one;
3. then frequency rank ascending (HSK-capped, `SRCH-070`);
4. then common readings before proper-noun readings at otherwise equal rank (the single tie rule of
   `GLB-013`);
5. then start offset ascending;
6. then entry id ascending.

`TXT-022` `[MUST]` When there are **no** candidates (the character is not part of any dictionary word
and has no Unicode-only entry),
the result instead carries up to 50 entries in which that character **appears**, ordered by frequency
then id. The sheet header changes from `Words at 「X」` to `「X」 appears in`.

`TXT-023` `[MUST]` When the position is not part of a run at all (whitespace/punctuation in `HANZI`
mode), the result is empty and the sheet header reads `At 「X」`, with the body `No dictionary entry`.

`TXT-024` `[MUST]` Candidates undergo variant merging under the active script mode (`SRCH-080`), keyed
by (start, length, displayed headword, displayed reading).

`TXT-025` `[MUST]` Span-candidate enumeration must be answerable from precomputed data (`DATA-100`) or
a single batched lookup of the at-most `maxWordLen^2 / 2` substrings, never one query per substring.

---

### 3. Shared lattice decoder

`TXT-026` `[MUST]` One **lattice decoder**, written once in shared (common) code and identical on
Android, iOS and Web — no native input-method library — finds the best word sequences through a
position lattice:
- **Input:** a lattice whose nodes are positions (character offsets for a passage; token offsets for
  romanised input) and whose edges are candidate dictionary words spanning `[i, j)`, each with its
  language-model word id (`DATA-152`) and an optional caller-supplied edge penalty (for example the
  abbreviation and partial-syllable penalties of `SRCH-050`…`SRCH-054`, or the unknown-character
  penalty of `TXT-012`).
- **Scoring:** the sum over the path of `log P(w | previous word)` — the bigram value when the pair
  exists in the bigram table (`DATA-153`, decoded through the quantisation codebook `DATA-154`),
  otherwise the left word's backoff weight plus the unigram log-probability (`DATA-152`) — plus the
  edge penalties. When the dataset has no bigram model (`DATA-155`), scoring is unigram only.
- **Search:** k-best Viterbi. Hypotheses are recombined on (node, last word); hypotheses scoring
  worse than the best at the same node by more than a beam width are dropped; at most a fixed number
  of candidate words per span is kept. `k`, the per-span cap and the beam width are caller
  parameters (Search's values: `SRCH-060`…`SRCH-068`; passage segmentation uses `k = 1`).
- **Output:** up to `k` distinct paths, best first, each with its score; ties broken
  deterministically (longer first word, then lower word id) so all platforms return identical
  results.
- **Data access:** language-model data is read in a bounded number of batched reads (one for the
  lattice's words, one for the bigram blocks of the distinct left words), never per edge, and no
  whole-table in-memory structure is built (`DATA-148`).
- It runs off the UI thread and is cancellable (`GLB-046`).

Users: multi-word combinations on Search (`SRCH-060`…`SRCH-068`) and, optionally, passage
segmentation (`TXT-012`).

`TXT-027` `[MUST]` **The entry of a word is chosen from its sentence** where the companion file has a word choice
model (`DATA-157`; Mandarin). The model never moves a word boundary: segmentation (`TXT-012`) comes first, and only
words written the same as several entries are asked about (得 de, dé, děi).
- Every entry of such a word gets a probability; the most probable one is the entry of the segment, and its reading
  is what every screen shows, colours and reads aloud. The others follow in that order in the candidate sheet
  (`TXT-021`) and in the groups of a sentence query (`SRCH-033`).
- The text is read one sentence at a time. Lines of a photo that run on into each other (`MED-110`) are read together,
  so the end of a line does not hide the context.
- Without the model (Cantonese, a file not yet downloaded on Web) the order is by frequency as before. When the file
  arrives, open passages are analysed again.

---

### 4. Interactive passage rendering

`TXT-030` `[MUST]` A passage is rendered as **one** text layout (never one composable per character),
with:
- base colour `muted`; matched segments in `fg`; per-character tone colours when tone colouring is on
  (`tone_colors`, `SET-010`) and a segment's tone count equals its character count (`GLB-066`);
- the selected character's code-point range highlighted with `highlight` background and semibold
  weight;
- word-boundary underlines when the boundary setting is on (`show_boundaries`, `SET-010`): for each
  matched segment, an underline
  drawn per character with 1.6 dp stroke, inset 1.25 dp at the word's leading and trailing edges (so
  adjacent words read as separate strokes), coloured in alternating shades (`GLB-061`) that flip per
  word;
- interlinear readings above matched segments (`TXT-034`);
- taps resolved by hit-testing the text layout for a character offset, then normalising to the start of
  the nearest **visible** code point.

`TXT-031` `[MUST]` Underlines and interlinear readings are drawn from the layout's per-glyph bounding
boxes so they follow line wrapping correctly.

`TXT-032` `[MUST]` This renderer is shared verbatim by: the Search passage card, the Reading passage,
each OCR text-view line (`CAM-069`) and each Voice transcript utterance (`VOICE-040`). It renders a
script-converted text (`TXT-081`…`TXT-084`, `CAM-135`, `VOICE-096`; `GLB-009`) exactly like an
original one: word-boundary underlines (`show_boundaries`), tone colours (`GLB-066`) and interlinear
readings all apply, computed from the analysis of the converted text. No surface turns either
setting off.

`TXT-033` `[MUST]` **Tappable characters** are all visible characters — punctuation, Latin, digits and
emoji included; only space, tab, CR and LF are excluded. **Stepping** (`GLB-058`) visits only
**covered** characters (`TXT-020`): previous/next move to the nearest covered character in that
direction, skipping whitespace, punctuation, Latin, digits, emoji and uncovered Hanzi. Coverage is
computed once per analysed passage from the same batched lookups as segmentation (`TXT-014`), for
example as a bitset over code points, never by a lookup per step. Tapping an uncovered character is
still allowed (`TXT-022`, `TXT-023`).

`TXT-034` `[MUST]` **Interlinear (ruby) readings** (`GLB-121`). The Reading passage, the Search
passage card, OCR text-view lines and the Voice transcript render readings above the Hanzi:
- each reading is the canonical reading of the entry chosen for the segment (`TXT-010`) — Pinyin with
  tone marks in Mandarin mode, Jyutping with tone digits in Cantonese mode — so no extra lookup is
  needed;
- when the segment's syllable count equals its character count, each syllable is centred over its
  character; otherwise the whole reading is centred over the segment's glyphs on the line where the
  segment starts, ellipsised if wider than the space available;
- unmatched characters, punctuation, Latin, digits and emoji carry no reading; neither does a
  Unicode-only entry without a reading for the active mode (`reading_source = none`, `DATA-190`),
  which is still covered and tappable but not tone-coloured (`GLB-066`);
- a reading takes its character's tone colour when tone colouring applies (`GLB-066`), otherwise
  `muted`; ruby text is about half the base text size;
- every line reserves a ruby band, so the line height does not depend on whether a given line has
  readings;
- the OCR image view overlay has no ruby;
- a reading that the sentence does not settle is marked (`TXT-036`).

`TXT-035` `[MUST]` Ruby visibility and interaction:
- when pronunciation is hidden (`GLB-120`) readings are not drawn but the ruby band stays reserved, so
  toggling never reflows the passage; tone colours and underlines are unaffected;
- a tap on the ruby band hit-tests to the character beneath it; the selection highlight covers the
  character and its reading;
- a new analysis of the same passage (live voice utterance, mode or script change, script conversion
  or `Show original` — `TXT-084`) replaces readings in the same frame as segmentation and tone
  colours;
- screen-reader labels follow `GLB-122`;
- the Reading and Subtitles destinations show the pronunciation toggle button (`GLB-120`).

`TXT-036` `[MUST]` **An uncertain reading** — a probability under 90 % for the reading shown, entries with the same
reading added together (`TXT-027`) — carries a small `?` in the warning colour behind the ruby text. It is drawn
only where the reading is, takes its own room, and the screen-reader label adds "reading not certain". Tapping the word lists
its readings, the most probable first.

---

### 5. The word-candidate sheet

`TXT-040` `[MUST]` Click or tap to pin the word choices. Below **760 dp**, use a non-modal bottom
sheet with a 256 dp peek, a 32x4 dp drag handle and a maximum width of 720 dp. At **760 dp** and
above, use a non-modal floating window draggable by its title bar. The breakpoint applies to
all input methods. The floating window animates from a matching hover preview if available, and
subsequent lookups replace the contents in place.
The floating window remembers where it was last moved (by drag or arrow keys): the nearer side
(left or right) and the nearer end (top or bottom) of the area it may move in, each with its
distance in dp, stored as one setting (`word_window_place`). It reopens at that place in every
window size and orientation, pulled inside the area when it would not fit, without changing the
stored place; a size or orientation change while it is open re-places it by the same rule. Until it
has been moved once, it opens beside the tapped word.
Mouse hover previews the same ranked candidates with numbered definitions that fit the available
space. The preview remains available while word choices are open. It hangs from the
hovered word, not from the pointer: under the word and level with its start, or over it when only that
side has room, so it stays still while the pointer moves within the word. The pointer only picks the character,
which keeps the hover until the pointer is 3 dp past its edge (a pencil trembles). The previous choices stay until the next ones are
found. The preview clears when the pointer moves into empty space, and passes input through to the content beneath it.
The sheet lies over every page, also one opened over another.

`TXT-041` `[MUST]` Header row: the title (`Words at 「X」` / `「X」 appears in` / `At 「X」`), then the
previous/next character stepper group (`GLB-058`, `TXT-033`; omitted when there is no navigable text
context), then a close button.

`TXT-042` `[MUST]` While a new lookup for the same context is in flight, the in-place progress
indicator (`GLB-033`) appears under the header and the previous rows stay visible and dimmed-disabled.
The sheet does **not** close and reopen when the selection moves.

`TXT-043` `[MUST]` Rows are compact entry cards (`SRCH-097`) including merge variants, definitions and
audio buttons. Empty state (after loading finishes): `No dictionary entry`.

`TXT-044` `[MUST]` Scrollable content behind a bottom sheet is padded by the currently **visible**
sheet height, live during the drag. In single-pane OCR review, the image reserves the sheet's peek
height from the moment it opens. Dragging the sheet beyond its peek does not resize the image again.
In wide landscape, an opened entry splits OCR review into an image pane and a right pane.
The floating window leaves the image viewport in place. The padding rule for scrollable
content also applies to the handwriting sheet (`HW-021`).

`TXT-045` `[MUST]` Word choices close on a second tap on the same character or on Escape. The bottom
sheet also closes when dragged down to hidden. Both close on the close button, back, tapping a row
(which opens the entry), changing destination, changing script or dictionary mode, and any change to
the underlying passage, including converting it or showing the original (`TXT-084`, `CAM-135`,
`VOICE-096`). A programmatic hide must not be mistaken for a user dismissal.
**Exception:** updates of the Voice transcript — the live utterance growing or being re-segmented,
or an utterance being committed — do not close the sheet; it stays open and refreshes in place
(`VOICE-041`).

`TXT-046` `[MUST]` The bottom safe inset is applied as a trailing list item inside the sheet, not as
padding on the sheet, so the drag handle stays at the top edge and the full list remains reachable.

`TXT-047` `[MUST]` Opening the sheet while the handwriting sheet is visible hides the handwriting
sheet; closing the word sheet restores it (`HW-020`).

---

### 6. Reading destination

`TXT-050` `[MUST]` The Reading destination contains, top to bottom:
- a multi-line outlined text field (4–8 lines before scrolling) with the placeholder
  `Paste or type a Chinese passage…`. The padding scrolls with the text. A translucent fade appears
  at an edge when more text lies beyond it;
- the first wrapping action row with `Paste` (filled accent, disabled when the clipboard has no usable
  text), `Clear` (outlined, disabled when the draft is blank), and the input-method button (`HW-003`);
- the second wrapping action row with the pronunciation toggle (`GLB-120`) and the script-conversion
  split button (`TXT-081`; disabled while the draft is blank);
- optional status text (clipboard message, `Reading…`, or an error);
- when analysed: the passage card (`TXT-030`, with interlinear readings `TXT-034`) and the sentence
  action row (`MED-020`): play/stop, translate — an external hand-off per `MED-030`…`MED-033`
  (Google Translate on Android and Web, Apple Translation on iOS) — and copy.

`TXT-051` `[MUST]` Typing, pasting or committing a handwriting candidate (`HW-015`) analyses the text
**automatically** as soon as it is non-blank; there is no separate "Analyze" button. Each edit
supersedes any in-flight analysis (`GLB-040`); the previous result stays on screen, with in-place
progress (`GLB-033`), until the new analysis replaces it (`GLB-030`). When the draft becomes blank
the result is removed at once.

`TXT-052` `[MUST]` `Paste` reads the clipboard, sets the draft, and analyses. When the clipboard has
no usable text it shows `Clipboard empty or unavailable` (only when invoked from a shortcut) and
otherwise silently updates availability.

`TXT-053` `[MUST]` Clipboard access is attempted **only while the app window has focus**, to respect
platform clipboard-access restrictions and avoid the system's "pasted from" toast on every launch.

`TXT-054` `[MUST]` Usable clipboard text = the primary clip has a text-like MIME type
(`text/plain`, `text/html`, `text/*`), at least one item, and the coerced text is non-blank.

`TXT-055` `[MUST]` Availability is refreshed when the window gains focus and when the primary clip
changes while focused.

`TXT-056` `[MUST]` The default draft is empty; there is no sample text.

`TXT-057` `[MUST]` A launcher shortcut `Read clipboard` opens the Reading destination and pastes
(`SET-050`).

`TXT-059` `[MUST]` Web platform: the clipboard read requires a user gesture and may require permission;
the `Paste` button must be present and must surface a permission failure inline rather than appearing
broken.

`TXT-080` `[MUST]` **Shared text** (`SET-056`; **Android only** — iOS has no share target in v1,
decided: `Q-042`). Text received from another app — `ACTION_SEND` `text/plain` or
`ACTION_PROCESS_TEXT` from a text-selection menu — selects the Reading destination and:
- **replaces** the current draft with the received text; there is no merge and no prompt;
- closes an open word-candidate sheet (`TXT-045`) and analyses the new draft automatically
  (`TXT-051`), chunked like any long passage (`TXT-015`);
- does not focus the field, so no keyboard or handwriting sheet appears by itself;
- is **consumed once** (the `SET-055` pattern): the intent action is cleared on handling, so
  activity recreation, rotation or a later activation never re-applies it.

Text that is blank after trimming opens Reading with the draft unchanged. `ACTION_PROCESS_TEXT` is
handled read-only: the app never returns modified text to the calling app. The clipboard is not
touched, and the received text is never logged (`GLB-090`). Received **images** go to the OCR
destination instead (`CAM-002`).

#### 6.1 Script conversion

Script conversion follows the shared view-state rule `GLB-009`. The control and its behaviour are
defined here once and reused by the OCR text view (`CAM-135`) and the Voice transcript
(`VOICE-096`). Conversion runs on the device with the OpenCC Kotlin Multiplatform library
(`ARCH-196`) and its dictionaries (`DATA-195`).

`TXT-081` `[MUST]` **The control.** A Material 3 **split button** sits to the right of the surface's
existing action buttons (Reading: the button row of `TXT-050`; OCR: `CAM-135`; Voice: `VOICE-096`):
- the **main action** (leading segment) is a text button whose label depends on the state:
  `Convert to Traditional` or `Convert to Simplified` while the original is shown (`TXT-082`), and
  `Show original` while a conversion is shown;
- the **menu** (trailing segment, a chevron labelled `Conversion options`) opens the conversion dialog
  (`TXT-083`).

`Show original` restores the original text; the main action then offers the conversion again, using
the source and target last confirmed in the dialog for this passage if any, else `TXT-082`. The
control is disabled while there is no text (blank draft, no recognised text, empty transcript).

`TXT-082` `[MUST]` **Script detection and the main action.** The script of the current original text
is detected on the device:
- count `s` = characters that occur only in the simplified set and `t` = characters that occur only
  in the traditional set (S-only: keys of OpenCC `STCharacters` that are neither keys of
  `TSCharacters` nor values of `STCharacters`; T-only: the mirror rule);
- `s + t = 0` → **Neutral**; `s / (s + t) ≥ 0.8` → **Simplified**; `≤ 0.2` → **Traditional**;
  otherwise **Mixed**; fewer than 3 distinguishing characters → low confidence, treated like
  Neutral;
- when Traditional, the regional variant is scored from the values of OpenCC `HKVariants` /
  `TWVariants` and `HKPhrases` / `TWPhrases`: a clear winner gives Traditional (Hong Kong) or
  Traditional (Taiwan), otherwise Traditional (OpenCC standard).

Main action: detected Simplified → `Convert to Traditional`; detected Traditional (any variant) →
`Convert to Simplified`. Neutral, Mixed and low-confidence text is assumed to be in the user's script
for the active mode (`SET-011`), and the main action converts to the other script. Detection never
converts by itself (the only default-on conversion is Voice, `VOICE-096`). The default Traditional
target of the main action is Traditional (Hong Kong) in Cantonese mode and Traditional (OpenCC
standard) in Mandarin mode. Detection runs on the original text after each analysis and is cheap
enough to share its off-UI-thread job.

`TXT-083` `[MUST]` **Conversion dialog.** Opened from the split button's menu; title `Convert script`;
two single-choice groups and the buttons `Cancel` / `Convert`:
- `Text is:` — `Simplified`, `Traditional (OpenCC standard)`, `Traditional (Hong Kong)`,
  `Traditional (Taiwan)`; the detected value (`TXT-082`) is preselected (the user's script for
  Neutral, Mixed or low-confidence text);
- `Convert to:` — `Simplified`, `Simplified (with mainland phrases)`, `Traditional (OpenCC standard)`,
  `Traditional (Hong Kong)`, `Traditional (Hong Kong, with phrases)`, `Traditional (Taiwan)`,
  `Traditional (Taiwan, with phrases)`. The options with phrases convert vocabulary too, e.g. 软件 → 軟體;
  each has a line that says so. A target the selected source has no configuration for is greyed out
  (disabled); conversion never chains through Simplified to reach it. If a source change disables the
  selected target, the selection moves to the main action's default target.

`Convert` applies the conversion to the original text (never to an already converted text) and the
main action becomes `Show original`. Every configuration OpenCC offers between these scripts is used
(decided 2026-12-25; "—" marks a greyed-out target):

| Text is ↓ / Convert to → | Simplified | Simplified, mainland phrases | Traditional (OpenCC) | Hong Kong | Hong Kong, phrases | Taiwan | Taiwan, phrases |
|---|---|---|---|---|---|---|---|
| Simplified | — | — | `s2t` | `s2hk` | `s2hkp` | `s2tw` | `s2twp` |
| Traditional (OpenCC) | `t2s` | — | — | `t2hk` | — | `t2tw` | — |
| Traditional (HK) | `hk2s` | `hk2sp` | `hk2t` | — | — | `hk2t` → `t2tw` | — |
| Traditional (Taiwan) | `tw2s` | `tw2sp` | `tw2t` | `tw2t` → `t2hk` | — | — | — |

`TXT-084` `[MUST]` **Conversion on the Reading passage** (`GLB-009`):
- the passage card shows the converted text; the text field always holds the **original** draft,
  which conversion never modifies;
- the converted text is re-analysed in full (segmentation `TXT-010`, span candidates, coverage,
  readings, tone colours and boundary underlines — `TXT-032`); both scripts are in the dataset, so
  converted text resolves to the same entries; the previous analysis stays until the new one is ready
  (`GLB-030`, `GLB-033`);
- converting, `Show original` and changing the options close the word-candidate sheet (a change of
  the underlying passage, `TXT-045`) and clear the selection, since phrase conversion can change the
  text's length;
- the sentence actions (play, translate, copy — `MED-020`) act on the displayed text;
- the conversion state belongs to the passage while it is on screen: editing the draft keeps it and
  converts the edited text with the same source and target; a new passage (`Clear`, `Paste`, shared
  text `TXT-080`) starts unconverted with fresh detection; it is not
  persisted across launches (`SET-014`) and never appears in a URL (`GLB-112`);
- conversion runs off the UI thread, is latest-only (`GLB-040`) and loads the OpenCC dictionaries it
  needs lazily on first use (`ARCH-196`); budgets: `PERF-059`. A conversion that changes nothing
  still shows `Show original`, with the status `Nothing to convert`. A conversion failure keeps the
  original on screen and shows `Unable to convert text` (`GLB-034`).

---

#### 6.2 English words in passages

`TXT-090` `[MUST]` **English segments.** With the English pack (`ENT-150`), the Latin runs of an
analysed passage are segmented as English: at each word the longest exact headword (or form) of up to
6 words wins (gaps between them only whitespace), then the next word. Words are letters with `'` `’` `-`
between letters; a word glued to digits is not one. A Latin word inside a matched Chinese headword
(卡拉OK) stays part of it. Every word of a segment is its own tap target with an **amber** segment
underline (Chinese keeps blue; no `EN` tag); a selected word is highlighted whole. Search (passage
card), Reading, OCR and Voice share this. In the word list each segment is one English card in
sentence order (`SRCH-028`); an unmatched Latin word is a compact row.

`TXT-091` `[MUST]` **Words at an English word.** Tapping an English word opens the shared word sheet
(`TXT-040`) titled `Words at「seat」`, listing every headword covering that word, longest first (`seat`
in `seat belt` lists seat belt, then seat; `belt` lists seat belt, then belt), as English cards
(`ENT-151`). The arrows step through the passage's covered positions (characters and English words).
Mouse hover previews them (headword, IPA, first line).

#### 6.3 Books

The Reading page has a library of books above its text field. A book is read in the app like a passage: every
word can be tapped, readings and tone colours follow the settings, and a voice can read it aloud
([04 — Entry and media](04-entry-and-media.md), `MED-100`…`MED-111`). Design approved 2026-12-25.

`TXT-110` `[MUST]` **Formats.** EPUB 2 and 3, Markdown and plain text, on every platform. What a file is
is decided by its contents; its name only separates Markdown from plain text. A file may be 200 MB.
PDF, Kindle files and picture-only (fixed-layout) EPUBs are refused with a message that names the reason.

`TXT-111` `[MUST]` **Plain text.** The encoding is found from the byte-order mark, then UTF-8, then GB18030
and Big5. The header and footer of Project Gutenberg are removed, and title, author and language are read from
them. Hard-wrapped lines are joined into paragraphs. Chapters come from numbered headings (第…回／章／節,
`CHAPTER`…), else from short lines standing alone; a list of contents at the start is not taken for chapters.

`TXT-112` `[MUST]` **What is kept of a book:**

| Part | Kept | How |
|---|---|---|
| Chapters, headings | yes | contents list; `Next chapter` at the end of each |
| Paragraphs, bold, italic, underline, emphasis dots, superscript | yes | |
| Quotes, lists, checklists, verse, rules | yes | |
| Pictures with captions | yes | scaled to the page |
| Notes | yes | a number in the text; opens over the page (`TXT-133`) |
| Tables | yes | columns wrap to fit the page; only a table with too many columns scrolls sideways |
| Formulas (LaTeX, MathML) | yes | set as formulas; an unknown command falls back to its source |
| Code | yes | monospace, scrolls sideways |
| Links | text only | a link would lead out of the book and take the place of the word lookup |
| The publisher's fonts, colours and layout; vertical text | no | the app's own page is used |
| Scripts, audio, video, forms | no | |

`TXT-113` `[MUST]` **Copy protection.** A book whose text is encrypted is recognised before anything is saved and
is not added. The message names the lock where it is known (Adobe, Apple, Readium LCP, Kindle). Encrypted fonts
alone do not keep a book out. The app never tries to get round a lock.

`TXT-114` `[MUST]` **Opening at once.** A long book opens as fast as a short one. A book of 60,000 characters or
more is kept a second time, in the form the app reads it into, in space the system may clear (iOS caches, Android
cache, a database of its own on the web), never in the user's folder. Opening it reads the list of chapters; the
text of a chapter is taken out when it is shown or counted. The copy counts only for the same version of the app and
the same size and date of the file; without one the book is read from its file and the copy is made again. It goes
with the book. The first page never waits for the cover, the contents list or the titles of other chapters. A
novel of 4.5 million characters in 1,400 chapters (optimised build, iPhone simulator, 2026-12-30): first page after
15–47 ms, before that 1.4–1.5 s as text and 0.4 s as EPUB each time; read without a copy 0.25 s and 0.4 s.

`TXT-120` `[MUST]` **Shelf.** The Reading page opens with `Library`: a Material carousel of the books, last read
first, each with its cover, author and progress; `+` adds a book and `See all` opens the library. One tap opens a
book where it was left. Conversion to the shown script (`TXT-123`) keeps bold, notes and other styles on their characters.

`TXT-121` `[MUST]` **Adding and details.** An added book opens `Add this book?` with everything filled in: cover,
up to five colours taken from the cover, title, author, language (from its letters; it only chooses the voice,
never the dictionary), script and HSK chart. The same page edits a book later, from the library and from the reader.

`TXT-122` `[MUST]` **Ways in.** The system's file picker (several files at once); on Android and iOS `Open with`
and Share for the formats of `TXT-110` (shared plain text without a file still goes to the draft, `TXT-080`);
drag and drop onto the shelf and the library page. `Project Gutenberg` in the `+` menu opens its Chinese books in
the browser, since the app itself has no internet access (`PROD-070`); the download comes back through `Open with`.
The HSK chart shows the share of words at each level, 1–6, 7–9 and other; only for Chinese books.

`TXT-123` `[MUST]` **Script.** The script of the file is detected (`TXT-082`). A book is shown in the app's script
unless the user chose otherwise for that book; `All options` opens the dialog of `TXT-083` with every conversion
OpenCC offers. The file is never changed, and place and progress stay when the script changes.

`TXT-124` `[MUST]` **Library page.** All books, sorted by last read, added or title, with search; a list on phones,
covers on wide windows. The three dots of a book open a sheet (a dialog on wide windows) with its HSK chart and
`Edit details`, `Share the file` and `Delete book`; deleting asks first and says what is lost.
The magnifier travels from the right to the left and turns into the back arrow when the search opens, and back
when it closes (a fade with reduced motion). A book's words by HSK level unfold once they are counted. Sheets run
behind the navigation bar, and what scrolls out at their top fades. The books scroll beneath a translucent title bar
(as in `TXT-140`), and `Add a book` is a pill (user decisions 2026-12-29).

`TXT-125` `[MUST]` **Where books are kept.** On Android and iOS the user picks a folder with the first book, or
keeps the books inside the app. In a folder of their own the user can see, copy and delete the files, and after
reinstalling the app choosing the same folder brings back books, details and places (`library.json` beside them).
It needs no permission. Web keeps books in the browser's storage for the site.

`TXT-126` `[MUST]` **Books to start with.** Four, easiest first. 指蜜鸟的复仇 is six illustrated stories of the African
Storybook Project in simple Chinese (CC BY 3.0): an EPUB in Simplified whose last page names authors, illustrators and
translator, which the licence requires. Then three classics written for ordinary readers: 落花生 (許地山, 1922), 一件小事
(魯迅, 1919) and 呼蘭河傳 (蕭紅, 1940), from the proofread texts of Chinese Wikisource, stored in Traditional, because
Traditional → Simplified is nearly free of ambiguity. All are shown in the user's script like any other book. Covers are made by people, never by AI,
and in the public domain or part of the book: 呼蘭河傳 has the cover of its 1940s edition; the peanut plate of 1887 and a
photo of Peking rickshaw pullers of 1917–1919 carry no title, so it stands on a label over them, in the shown script
(`design/book-covers/make.py`). They are part of the app: `Remove from library` takes one out and
keeps its place, and the + sheet then offers `Bring back the sample books`.

`TXT-130` `[MUST]` **Page.** Vertical scrolling. Nothing is shown at the bottom of the page. At the top float a round
back button, title and author, and one pill with play, contents and three dots. The bar hides
when scrolling down and returns when scrolling up. The text fades softly and stays visible almost to the top edge; under the controls the fade is strong enough to keep the title legible. An open
book has the whole window: the rail of a wide window slides away and returns when the book is closed. While the voice
reads and the bar is hidden a round pause button stays; after pausing it stays for a few seconds.

`TXT-131` `[MUST]` **Place.** The place is a block and a character of a chapter, saved while reading, so it survives
a new text size, script, window size or restart.

`TXT-132` `[MUST]` **Words.** Readings, their HSK level (`SET-030`) boundaries and tone colours follow the books' settings (`SET-039`). A tap opens the word sheet of `TXT-040`…; it never skips the choice between several words. Text is
analysed a few paragraphs ahead of the page, never the whole book.

`TXT-133` `[MUST]` **Notes** open over the page, and their words can be tapped too.

`TXT-134` `[MUST]` **Three dots:** progress, `Edit`, theme and page colour (`SET-040`), text size, script, `Show pronunciation` with its HSK level, `Reading boundaries`, `Tone coloring` (`SET-039`),
voice speed (`SET-033`), pauses (`SET-035`), voice (`SET-032`) and `Words to study` (`TXT-140`).

`TXT-135` `[SHOULD]` **Scroll mark.** While the reader scrolls, a slim mark on the right edge shows the place in the chapter,
without a number (user decision 2026-12-27; the part of the book that is read is in the three dots, `TXT-134`). It moves with the
page, evenly and never against it, and keeps its length while it is shown. It fades out a second after the page rests, and does
not appear when the voice moves the page or the whole chapter fits on the screen.

`TXT-136` `[MUST]` **The sentence of a tapped word.** In a book and in OCR the list of the word sheet ends with `This sentence`,
with `Listen`, `Translate` and `Copy` (`MED-020`). It is an item below the last card and scrolls with the cards; it is never
fixed to the bottom of the sheet, and the sheet opens no higher than without it. On a photo the sentence is tinted; in a book only the tapped character is marked.

`TXT-137` `[MUST]` **Hover while the voice reads.** Pointing at a word shows its choices as when nothing is read (`TXT-040`).
When the voice moves the page the preview closes, and words that pass under a mouse lying still show nothing: the next
preview comes when the mouse itself moves.

`TXT-138` `[MUST]` **Table of contents.** It has the levels of the file: the nested contents list of an EPUB, the headings of a
Markdown file, volumes and their chapters in plain text. A line leads to its place; a line with others under it has an arrow
that opens and closes them. Beside `Close` one button expands everything or, when everything is open, collapses to the
outermost level; a book without levels has no such button. What is open is kept for each book, in `library.json`. Until the
user opens or closes something, only the way to the current chapter is open. The current chapter is marked, or the closed
section it is in. (User decision 2026-12-27.)

#### Words to study

`TXT-140` `[MUST]` **Page.** Opened from a book's line (`TXT-146`) or three dots in the library (whole book) and in the reader (the chapter being
read), for Chinese books. It shows the numbers of `TXT-141` and the list of `TXT-142`: two pages below 840 dp, two panes from
there, with the chapter button at the right edge of the first pane and `Save` at the right edge of the second. What
scrolls goes from edge to edge under a bar of the page's colour that lets it show through, without a line or shadow.
A word to study is one the user does not know (`TXT-148`). A book with a single chapter has no chapter
choice: the whole book is the same thing.

`TXT-141` `[MUST]` **Numbers.** Length in words and characters; average sentence; different words and characters, and how
many of them are used more than once, as a number and in per cent (user decision 2026-12-27); words and characters by HSK level. `Leave out words used once` is on
at the start, because such words make a book look harder than it is; when it is off they are the lighter part of each bar. The page also says
how much of the text the words up to the level make up.

`TXT-142` `[MUST]` **List.** The most used words first, with how often each is used and its level; filtered by level and by
number of uses. Splitting the text gives the written word only. A word with one reading shows it with all its meanings; one with several shows all
readings and `3 possible readings`, which opens them in place. Its level is that of the easiest reading. A word that is not in HSK says so, also when all its characters are. The app never picks one for the user. A
reading opens its entry. This is how it is in Cantonese and without the word choice model; with it, `TXT-149` applies.

`TXT-149` `[MUST]` **One reading.** With the word choice model (`TXT-027`) the sentences decide which word a spelling stands for, as in the reader: 还 hái and
还 huán are two words with their own counts, ticks, points and cards, and no word of a Mandarin text has several readings. Where there is nothing to choose, the
usual reading counts. In an Anki deck that holds both, each has a card of its own.

`TXT-143` `[MUST]` **Chapter.** The button at the top names the part that is shown. Its sheet lists the whole book and every
chapter, each with its number of words to study, and marks where the user is.

`TXT-144` `[MUST]` **Save words** has a page of its own, opened with `Save` from the list and from the card of `TXT-147` (user decision 2026-12-30: "Build your card").
Its first choice is `In app` (user decision 2027-01-02): the words go into one or more lists, `My words` at first, or a new one; lists that feed the flashcards say
so. It takes every word of the list (user decision 2027-01-02: no `How many`; `Used at least` and the other choices of the list set the number), leaves out what the dictionary does not have and what the chosen lists hold already, and can be undone. Where nothing is kept (Web) the choice is not there.
The other choices are for Anki, Pleco, Quizlet or Excel, and the page shows the first card, front and back, or the first lines of the table as they will come out.
- *Anki and Quizlet:* character, pronunciation, meaning and HSK level each go on the front, on the back or nowhere; at first character and pronunciation
  on the front, the meaning on the back. A card needs something on both sides.
- *Excel:* one column each, switched on or off, under a line of names; as `.xlsx` or `.csv`.
- *Pleco:* one line per reading with numbered pinyin, the only kind its import reads; Pleco makes the cards itself.
- *Pinyin* with accents (at first) or tone numbers. Not asked for Pleco, nor for Jyutping, which has numbers anyway.
- *Order:* as the words first come up in the book (at first, so that they are learned just before they are read), most used, by HSK level, or alphabetical
  by syllable and tone.

All choices are kept (`word_export`). A word with several readings brings all of them, each before its own meaning, unless the card leaves the
pronunciation out or asks for it. An Anki deck (`.apkg`) opens with nothing to set; a word exported again with the same layout updates its card and keeps its
progress, another layout is a note type of its own. Quizlet has no import of files: its lines are copied, 1,000 at most, and the page says so when there are more. Files go to the system's
share sheet, on Web to the downloads.

`TXT-145` `[MUST]` Words are counted a chapter at a time, the one being read or chosen first. The page shows what there is after every chapter:
the numbers and the list of the whole book grow about twice a second, with how many chapters are counted (user decision 2026-12-30);
`Save` waits for the end. The text is cut up in memory, without a question to the database for each paragraph, into exactly the words
the reader shows. A novel of 4.5 million characters must neither run out of memory nor keep a phone busy for minutes, so each word is kept once and chapters
point at it. The result is kept beside the book in the books folder (`<book>.words`), so that a book is counted once (user decision 2026-12-27). It is
counted again after an update of the app or its dictionary, or when the script of the book is changed; the file goes with the book when that is
deleted. Meanings are looked up for the words near the screen only.

`TXT-146` `[MUST]` **In the library.** Under the progress of every Chinese book, in the list and under the covers, a line in the accent
colour opens its words, whole book (user decision 2026-12-29: a line, no cards). It says how many there are to study, the number the page
shows when it opens: words above the level of `TXT-140` that the book uses more than once. The number is kept with the book in `library.json`. Books that were
never counted are counted while the app is open after a visit to the library, one at a time and once each; until then, and for a book without such words, the line says `Words to study`.

`TXT-148` `[MUST]` **What the user knows.** The words of a book or chapter begin with `You know {0}% of the words in this chapter` and the numbers of known,
learning and new words; learning has points or a flashcard but is not known yet (`KNOW-001`). The list shows new and learning words at first, each with its tick
and, when learning, `Read 4 times, 6 to go`. The choice of an HSK level is gone; `Save` takes the words that the list shows.

`TXT-150` `[MUST]` **Sections.** A text without chapters that is longer than one section is cut when it is imported: 1,000, 2,000 (chosen at first) or 5,000
characters, or the whole text, with the number of sections below. Cuts are between paragraphs, or between sentences where a paragraph is too long. The book's
details can change the length; the place and the points stay.

`TXT-147` `[MUST]` **Flashcards card.** At the bottom of the numbers, under everything else, a card in the accent colour says `Flashcards for this book` (or chapter)
with the number of words, beside three little cards with words from the list; it opens the page of `TXT-144` (user decision 2026-12-30). The button to the list stays as it is.
Without words to study there is no card.

---

### 7. Performance

`TXT-060` `[MUST]` Targets for analysis, tap-to-sheet and stepping: `PERF-050`.

`TXT-061` `[MUST]` Analysis, candidate enumeration, lattice decoding and hydration all run off the UI
thread and are cancellable.

---

### 8. Edge cases (all `[MUST]`)

`TXT-070` A stepper direction is disabled when no covered character (`TXT-033`) exists in that
direction — for example after a tap on the first covered character, or on punctuation that precedes
every word.

`TXT-071` A supplementary-plane Hanzi is one tappable unit and its highlight covers both UTF-16 units.

`TXT-072` A passage containing only punctuation produces one inert group and, in Search, `isSentence`
true with a single inert row (a Search query of only punctuation is blank, `SRCH-160`).

`TXT-073` Adjacent unmatched segments merge into one inert group; a matched segment between them splits
them. In Search a foreign word or a punctuation run also splits them: each is a group of its own
(`SRCH-028`, `SRCH-029`), so `龘，龘` is three groups and `龘龘` one.

`TXT-074` A text whose analysis fails leaves the draft intact, shows the error, and lets the user retry
by editing.

`TXT-075` A span lookup against an analysis from a previous data generation returns an empty span
result, never throws.

`TXT-076` Tapping the same character twice re-opens (or keeps open) the same sheet without flicker.

`TXT-077` Segmenting a run longer than `maxWordLen` works by construction; runs shorter than it are
handled without index errors.

---

### Deferred (post-v1) and withdrawn

- `TXT-058` — withdrawn: there is no OCR entry point on Reading; OCR is reached only through its own
  destination, its shortcut and image sharing (`CAM-002`; decided: `Q-050`).

## Camera / OCR

**Android, iOS and Web** (`PROD-021`, `PROD-022`, `PROD-052`). Every platform offers the same image
inputs — live camera feed, picking a local file, drag and drop, and paste (`CAM-130`) — and only the
recognition runtime differs: the PP-OCR ONNX models are bundled on Android and iOS and fetched
on first use of OCR on Web (`CAM-051`, `CAM-134`). Read
[02 — Global Conventions](02-global-conventions.md) and the Text Analysis part of this document first
— the tap-to-word behaviour is shared.

This spec contains **new requirements** that do not exist in the reference app: tap to focus
(`CAM-030`), explicit flash control (`CAM-035`), saving the captured image to the photo library
(`CAM-071`), an auto-save setting (`CAM-080`), drag-and-drop and paste input on a camera-first
input screen (`CAM-130`…`CAM-133`), OCR on Web (`CAM-134`) and script conversion of the recognised
text (`CAM-135`). OCR is also a **primary destination** rather than the reference app's modal surface
(`CAM-006`…`CAM-009`).

---

### 1. Destination and entry points

`CAM-001` `[MUST]` Camera/OCR is the content of the `OCR` primary destination (`PROD-050`,
`PROD-052`), not a surface presented over another destination. It uses the standard destination
transition, and the primary navigation stays visible in every phase; content is laid out in the area
above the bottom bar (or beside the rail).

`CAM-002` `[MUST]` Entry points:
1. the `OCR` navigation destination;
2. a static launcher/quick-action shortcut `Open camera` (`SET-050`), which selects the OCR
   destination in the capture phase with the live feed, discarding any retained capture;
3. **Android only:** an image shared from another app — `ACTION_SEND` `image/*` (`SET-054`) — which
   selects the OCR destination and shows the shared image in review (`source = GALLERY`), replacing
   any retained capture. iOS has no share target in v1 (decided: `Q-042`).

There are no other entry points: neither the empty Search screen nor the Reading destination has OCR
access cards (decided: `Q-050`). Within the destination, an existing image is supplied with the
image-picker button (`CAM-007`), by dropping it anywhere on the destination (`CAM-131`) or by
pasting it anywhere on it (`CAM-132`). Shared **text**
goes to Reading (`TXT-080`). On Web the static shortcuts are absent (`SET-053`); the destination is
reached from the navigation or its route `/ocr` (`GLB-110`).

`CAM-003` `[MUST]` Selecting the destination from the navigation shows the retained state (`CAM-008`):
the review of the retained capture if one exists, otherwise the input screen (the live feed,
`CAM-006`, `CAM-133`). Starting a new capture
(shutter, `Retake`, picking, dropping, pasting or receiving an image) replaces any previous capture,
recognition result, selection, conversion state (`CAM-135`) and error.

`CAM-004` `[MUST]` The destination has exactly two phases:
- **Capture phase** — no image yet: the input screen of `CAM-006` / `CAM-133` (the live viewfinder,
  or its permission or camera-unavailable state, with the pick button), or a decode spinner/error
  (source = gallery: picked, shared, dropped or pasted).
- **Review phase** — an image exists: the image with recognition overlay, or the text list.

`CAM-005` `[MUST]` `source` is `CAMERA` or `GALLERY` and determines the review header's primary
action and whether the image can be saved (`CAM-072`). Picked, shared, dropped and pasted images all
have `source = GALLERY`.

`CAM-006` `[MUST]` At **every window width** and on every platform, opening the OCR destination with
no retained capture goes **straight to the live camera feed** — no intermediate screen; the camera
feed is the main element of the input screen (`CAM-133`). If camera access is not granted, the
viewfinder frame shows the permission rationale panel instead (`CAM-010`…`CAM-014`), and where there
is no usable camera it shows the unavailable state (`CAM-015`); the image-picker button stays
available in both.

`CAM-007` `[MUST]` An **image-picker** icon button sits on the viewfinder, bottom-leading beside the
shutter, always visible, labelled `Choose from gallery` (Android, iOS) or `Choose file` (Web,
`GLB-080`). The picker opens the platform photo picker or file chooser (`CAM-016`); a picked image
goes to review with `source = GALLERY`. The button is available in every capture-phase state,
including the permission panel and the camera-unavailable state (`CAM-015`). It is the only
image-input control besides the shutter: drop and paste have no button or label of their own
(`CAM-131`, `CAM-132`).

`CAM-008` `[MUST]` **State retained, hardware released.** Leaving the OCR destination for another
destination keeps the capture state within the session: the captured image, its recognition result,
the Image/Text view choice, zoom/pan, text-list scroll position and flash state (`GLB-050`). An open
word-candidate sheet closes (`TXT-045`). The camera device and preview are released when the
destination is left (torch off) and reacquired on return when the capture phase is shown, re-checking
permission (`CAM-013`) and re-applying the flash state (`CAM-038`). A recognition in flight when the
user leaves runs to completion and its result is shown on return. Nothing is persisted across
launches (`SET-014`).

`CAM-009` `[MUST]` Re-tapping the already-selected OCR destination while reviewing a capture returns to
the input screen — the live feed (`CAM-133`) — discarding the capture (`PROD-053`); in the capture phase it has no effect. The
destination exists on every platform (`PROD-022`); only the static shortcut is absent on Web
(`SET-053`).

---

### 2. Permission handling

`CAM-010` `[MUST]` The camera permission is requested **lazily**, only when the viewfinder is first
shown (the first visit to the OCR destination, `CAM-006`) — never at app start. On Web the camera is opened with
`getUserMedia` (preferring the rear camera, `facingMode: "environment"`), which shows the browser's
own permission prompt; Web needs a secure context, which `szdict.com` provides.

`CAM-011` `[MUST]` Pre-grant state shows a permission prompt panel inside the viewfinder frame: a
camera icon, the rationale `Camera access is needed to recognize Chinese text in photos.`, and one
button:
- first time: `Allow camera` (triggers the system prompt);
- after a soft denial: `Try again`;
- after a permanent denial: `Open app settings` (deep-links to the app's settings page). On Web, which
  cannot open browser settings, the panel instead reads
  `Camera access is blocked. Allow it in your browser's site settings, then try again.` with
  `Try again`.

`CAM-012` `[MUST]` Permanent denial is detected by the platform's "should show rationale" signal being
false after a denial (Android) / the authorisation status being `denied` or `restricted` (iOS) / the
Permissions API `camera` state being `denied`, or `getUserMedia` failing with `NotAllowedError` where
that API is unavailable (Web).

`CAM-013` `[MUST]` Permission state is re-checked on every resume and on every return to the
destination, so granting it in system settings and returning starts the viewfinder without further
interaction.

`CAM-014` `[MUST]` The "already asked" flag survives configuration change so the copy does not revert
to `Allow camera` after a rotation.

`CAM-015` `[MUST]` If the camera device cannot be bound (no camera, hardware in use, emulator without
a camera, a desktop browser without a webcam — `NotFoundError` / `NotReadableError` on Web), the frame
shows `The camera is unavailable on this device.`; the pick button stays visible (`CAM-007`) and
drop and paste keep working (`CAM-131`, `CAM-132`).

`CAM-016` `[MUST]` The image button opens the platform chooser directly: Android Photo Picker,
iOS `PHPickerViewController`, or a Web file input with `accept="image/*"` and no capture hint.
The chooser grants access to the selected image and needs no broad photo-library permission.

`CAM-017` `[MUST]` Declared permissions (the merged-manifest policy and its CI check are
`ARCH-104`…`ARCH-106`):
- camera — `android.permission.CAMERA`; `NSCameraUsageDescription`;
- microphone — `android.permission.RECORD_AUDIO`; `NSMicrophoneUsageDescription` — used **only** by
  Voice transcription (`VOICE-010`), never by the camera;
- saving to the gallery — Android needs no permission when writing through `MediaStore` on API 29+,
  and `WRITE_EXTERNAL_STORAGE` with `android:maxSdkVersion="28"` for API 26–28 (minimum API 26:
  `PROD-025`; decided: `Q-092`); iOS needs `NSPhotoLibraryAddUsageDescription` (add-only; decided:
  `Q-112`);
- Web declares nothing: the camera is a browser permission prompt (`CAM-010`), and file pick, drop and
  paste need no permission beyond the browser's clipboard rules (`CAM-132`).

Broad photo-library read permissions must never be declared.

---

### 3. Viewfinder

`CAM-020` `[MUST]` The preview is a **4:3** frame, centred in the area above the navigation,
horizontally inset 20 dp, with large corner rounding. 4:3 is deliberate: 16:9 modes crop sensor rows,
and OCR wants the full sensor area. The preview and the capture share the same aspect ratio so what
the user frames is exactly what is recognised.

`CAM-021` `[MUST]` Preview scaling is fit-centre (letterboxed), never cropped. The picture is upright in every
interface orientation: from the moment the camera opens, after a change of lens, and after the device
is turned, including straight from one landscape side to the other.

`CAM-022` `[MUST]` The rear camera is used by default, on every visit (on Web where the device has
one, `facingMode: environment`; a desktop webcam is used as is). The **front camera is selectable**
as a named entry of the lens menu (`CAM-028`): `Front` (zh-Hans / zh-Hant `前置`), after the rear
lenses with a camera-switch icon; the chip then reads `Front`. Its preview is mirrored as the system
camera shows it (iOS: the preview layer's automatic mirroring; Web: `scaleX(-1)` on a `user`-facing
track; Android: `PreviewView`'s own front-camera mirroring), but the captured image used for OCR and
saving is never mirrored. Flash and torch follow the front camera's own capabilities (`CAM-037`;
usually none, so the flash button is hidden).

`CAM-023` `[MUST]` A 72 dp circular accent shutter button sits bottom-centre inside the frame. While a
capture is in flight it is disabled and shows a 30 dp progress indicator.

`CAM-024` `[MUST]` Below the frame: any error text. (The image picker is on the viewfinder:
see `CAM-007`.)

`CAM-025` `[MUST]` The camera is bound only while the capture phase of the OCR destination is visible
and the app is in the foreground. It is released when the user leaves the destination (`CAM-008`) or
the app is backgrounded, and rebound on return. It may stay bound during review for a fast `Retake`,
with the torch off. A capture that completes after release is discarded and its resources closed.

`CAM-026` `[MUST]` Captures deliver an **upright** working image for analysis: the sensor rotation is
applied, EXIF is resolved, and the longest side is capped at 2560 px (bounding a decoded frame at
roughly 26 MB — an explicit exception to the single-allocation limit of `PERF-080`). All recognition,
overlay and hit-testing coordinates are in this upright working image's pixel space. The original
capture is kept separately for saving (`CAM-073`, `CAM-074`); it is never used for analysis. On Web
the capture is taken with `ImageCapture.takePhoto()` where supported, otherwise as a frame grabbed
from the video track at its highest available resolution; the preview requests a 4:3 track where the
browser allows it and otherwise letterboxes and captures the same visible region.

`CAM-027` `[MUST]` Capture failure shows `Could not take a photo. Try again.`; post-processing failure
shows `Could not process the captured photo.` Both leave the viewfinder usable.

`CAM-028` `[MUST]` **Lens selector.** A compact chip sits just above the shutter (content description
`Camera lens`, state = its label). It names the **selected camera** — the entry the user picked, or
the one the camera opened with — and never changes with the zoom. A tap opens a menu of **cameras
only** (physical rear lenses and the front camera, `CAM-022`; never a digital zoom level) with a
check on the selected entry; choosing one switches to it. Hidden with fewer than two entries.
- Labels: with several rear lenses, each is labelled by its zoom factor relative to the main wide
  camera (`0.6×`, `1×`, `3×`, `5×` — what the device really has) and the front camera `Front`. With a
  single rear lens beside the front camera the two entries are named by facing: `Back` and `Front`
  (zh-Hans `后置` / `前置`, zh-Hant `後置` / `前置`), and the chip reads `Back` or `Front`.
- Android enumerates every camera CameraX can open (`ProcessCameraProvider.availableCameraInfos`,
  i.e. the ids `CameraManager.getCameraIdList()` returns to the app; some vendors list only the main
  rear and the front camera to third-party apps, e.g. vivo through `vendor.camera.aux.packagelist`,
  which then gets `Back` / `Front`). The rear camera opened is CameraX's default unless a back
  logical multi-camera reaches more lenses by zoom, which is opened instead; its lenses are its
  physical cameras (`CameraInfo.getPhysicalCameraInfos()` + focal length / sensor width, relative to
  the lens closest to the logical camera's own field of view; the ultra-wide at the minimum zoom of
  Camera2 `CONTROL_ZOOM_RATIO_RANGE`, telephotos snapped to whole numbers), each selected by setting
  that zoom ratio; without physical-camera info a minimum zoom below 1 stands for an ultra-wide.
  Other rear cameras that are not its physical lenses and not covered by one are listed by focal
  length / sensor width relative to the main camera and opened by rebinding to that camera id; the
  front camera likewise. iOS: the back virtual device (triple / dual-wide / dual) and its
  `virtualDeviceSwitchOverVideoZoomFactors`, display factor = zoom factor ÷ the wide camera's
  switch-over factor (ultra-wide = `0.5×`, as in the Camera app); without one, the separate rear
  cameras labelled from their field of view; the front camera is the `builtInWideAngleCamera` at the
  front position, swapped in as the session input.
- Choosing an entry applies that lens and resets any pinch zoom to the lens's base. Pinch zooms
  continuously (on a logical or virtual camera it may cross physical lenses internally); the chip and
  the check stay on the selected entry. Pinches and taps on the controls stay with the controls (they
  are above the preview's gesture layer); a tap elsewhere in the preview focuses (`CAM-030`).
- Web lists `enumerateDevices()` video inputs by label (`Camera 1`, `Camera 2`… until access is
  granted; the list is refreshed after the stream opens and on `devicechange`); choosing one restarts
  the stream with that `deviceId`, remembered for the session only. User-facing inputs are listed like
  any other; the default stays `facingMode: environment`.
- The camera opens at `1×` on every visit; only the Web choice outlives leaving the destination.

#### 3.1 Tap to focus — NEW

`CAM-030` `[MUST]` Tapping a point in the preview requests **autofocus and auto-exposure metering at
that point**.

`CAM-031` `[MUST]` The tap coordinate is converted from view space to sensor/preview metering space
using the same fit-centre transform as the preview, so the focus point is exactly under the finger.

`CAM-032` `[MUST]` A focus reticle is drawn at the tap point: it appears immediately, animates a small
scale-in, then indicates the outcome (converged / failed) and fades out after about 1.2 s.

`CAM-033` `[MUST]` The focus request has a timeout of about 5 s, after which the camera returns to
continuous autofocus. Tapping again cancels and replaces an in-flight request.

`CAM-034` `[MUST]` A tap has no effect where the active camera exposes neither point metering nor
exposure compensation. On Web, point metering uses the track's `pointsOfInterest` and `focusMode`
capabilities.

#### 3.2 Flash / torch — NEW

`CAM-035` `[MUST]` A flash icon button in the viewfinder's top-trailing corner shows the current
mode's icon (flash off / auto / on, flashlight) and opens a menu of icon + label rows with a check on
the current mode. Content description `Flash`, state = the mode's label.

`CAM-036` `[MUST]` Modes, in menu order: `Flash off`, `Flash auto`, `Flash on` (capture flash) and
`Flashlight` (torch: the light stays on continuously while framing and through the capture, with the
capture flash off). Android: `ImageCapture` flash mode OFF / AUTO / ON, and `enableTorch(true)` with
flash mode OFF for `Flashlight`. iOS: `AVCapturePhotoSettings.flashMode` off / auto / on, and
`torchMode` on for `Flashlight`.

`CAM-037` `[MUST]` Only the modes the **active camera** supports are listed (a separate ultra-wide
camera may have no flash); a chosen mode it cannot do applies as `Off` and comes back with a lens that
can. The button is hidden when nothing besides `Off` is supported (no flash unit and no torch). On
Web: `Flashlight` where the track's `getCapabilities()` reports `torch`, `Flash auto` / `Flash on`
where `ImageCapture.getPhotoCapabilities().fillLightMode` reports `auto` / `flash`; hidden elsewhere
(`PROD-023`).

`CAM-038` `[MUST]` The chosen state persists for the session and is re-applied when the camera is
rebound after backgrounding or after returning to the destination. It is **not** persisted across
launches: every launch starts at `Off`, matching platform camera apps (decided: `Q-040`).

`CAM-039` `[MUST]` `Flash on` means the flash fires at capture. The torch is lit only in
`Flashlight`, and is put out when the destination is left, when the app goes to the background (it is
relit on return) and whenever the camera is released (`CAM-025`); other modes never leave it on after
a capture.

After tapping to meter a point, the viewfinder shows an exposure compensation slider when the
active camera supports bias adjustments. Android uses CameraX exposure compensation, iOS uses
AVFoundation exposure bias, and Web uses the track's exposure compensation capability.

On Android, the viewfinder offers HDR and Night mode switches according to the active lens's
CameraX extensions. Selecting one effect turns off the other.

---

### 4. Image ingestion (picker / share / drop / paste)

`CAM-040` `[MUST]` Picking, dropping, pasting or receiving an image immediately switches the
destination to the capture phase with `source = GALLERY` and shows a centred spinner while decoding.

`CAM-041` `[MUST]` Decoding applies EXIF orientation and downscales to the same 2560 px cap, using a
hardware-independent (software) allocation so the bitmap can be read by the recogniser (Web:
`createImageBitmap` with `imageOrientation: "from-image"`). Accepted inputs are the image formats the
platform decodes (at least JPEG, PNG and WebP; HEIC where the platform decodes it; the first frame of
an animated image).

`CAM-042` `[MUST]` Decode failure shows the error text plus a `Choose another image` button; back (or
the `Camera` action) returns to the input screen (`CAM-006`, `CAM-133`). Messages:
`Could not open that image.` (picker) / `Could not open the shared image.` (share intent) /
`Could not open the dropped image.` (drop) / `Could not open the pasted image.` (paste).

`CAM-043` `[MUST]` A shared image (Android) is **consumed** once — the intent action is cleared on
handling — so activity recreation, rotation or a later activation does not re-handle the same image.

`CAM-044` `[MUST]` Decoding must not be tied to a composable's lifetime; it runs on a scope that
survives the picker's own recomposition so a rotation mid-decode does not lose the image.

#### 4.1 Image inputs on every platform

`CAM-130` `[MUST]` **Same inputs everywhere.** Android, iOS and Web all offer the same four ways to
supply an image, and each leads to the same review flow:
1. the **live camera feed** (`CAM-020`…`CAM-039`; Web: `getUserMedia`, `CAM-010`) → `source = CAMERA`;
2. **picking** an image from the photo library or local files (`CAM-007`, `CAM-016`);
3. **drag and drop** of an image anywhere onto the OCR screen (`CAM-131`);
4. **paste** of an image from the clipboard anywhere on the OCR screen (`CAM-132`).

Inputs 2–4 give `source = GALLERY` and go through decoding (`CAM-040`…`CAM-044`). Any of them,
in any phase (capture or review), replaces the current capture (`CAM-003`). Only the camera's
hardware capabilities (focus, flash/torch) differ per platform and browser (`CAM-034`, `CAM-037`).

`CAM-131` `[MUST]` **Drag and drop.** The **entire OCR screen** (the destination's whole content
area, viewfinder or review included) is a drop target in every phase on every platform (Android:
`DragAndDropPermissions` for drops from other apps, for example in split screen, freeform windows or
ChromeOS; iOS: `UIDropInteraction`, for example from Files or Photos in Split View or on iPad; Web:
HTML drag-and-drop with files). Drop has **no dedicated UI element** — no drop zone, button or label:
- while an acceptable item is dragged over the screen, a subtle highlight of the whole content area
  (a thin accent outline, no text) is the only feedback; it disappears when the drag leaves or ends;
- the first image of the dropped items is used and any others are ignored; a drop with no image
  (text, other files) shows `That file is not an image.` and leaves the current state unchanged;
- an image dragged from a web page that arrives only as a URL is not fetched (no network request
  for user content, `GLB-090`): it is treated as not an image;
- a successful drop is announced to assistive technologies as `Image dropped` (`GLB-084`).

`CAM-132` `[MUST]` **Paste.** An image on the clipboard can be pasted **anywhere on the OCR screen**
in every phase. Paste has **no dedicated UI element** — no `Paste image` button or label:
- wherever a hardware keyboard is present, by **Ctrl+V** / **Cmd+V** while the destination is shown,
  whatever has focus within it (Web: the document `paste` event; Android and iOS: the platform paste
  key command, a user-initiated paste, so iOS shows no paste-permission alert);
- on Android and iOS without a keyboard, a long-press on the viewfinder area in the capture phase
  opens the platform's standard edit menu with `Paste` (system UI, not an app control), enabled only
  when the clipboard holds an image (`image/*`, following the clipboard rules of
  `TXT-053`…`TXT-055`); on Web the browser's `paste` event is the only path;
- a paste with no image on the clipboard shows `No image on the clipboard.`; text on the clipboard
  is never sent to OCR (text is read in Reading, `TXT-052`); on Web the image is taken from the
  `paste` event's data, so no clipboard permission is requested;
- a successful paste is announced to assistive technologies as `Image pasted` (`GLB-084`);
- the clipboard is only read on an explicit paste action, never polled for content.

`CAM-133` `[MUST]` **One camera-first input screen.** The capture phase has the same input screen at
every window width and on every platform: the **camera feed is the main element** (the viewfinder of
`CAM-020`…`CAM-039`, `CAM-006`) with the always-visible pick button (`CAM-007`). There is no
width-dependent layout, no drop zone and no secondary camera option; drop and paste act on the whole
screen without controls (`CAM-131`, `CAM-132`). Where there is no camera (for example a desktop
without a webcam) or access is denied, the camera area shows the permission or unavailable state
(`CAM-011`, `CAM-015`) and the pick button stays.

---

### 5. Recognition

`CAM-050` `[MUST]` Recognition runs on a background thread against the upright working image, with a
**20 s timeout**. While it runs, the review phase shows a linear progress indicator along the
top edge of the image frame. The header and view toggle remain usable. Lines are shown
and usable as they are read: an update never closes the word sheet of a line that is still there, and
never replaces a line the user has corrected unless a longer line contains it.

`CAM-051` `[MUST]` The recogniser must be a **Chinese-capable, on-device, offline** text recogniser;
images and recognised text never leave the device. Android and iOS: the PP-OCRv4 mobile text
detector, the PP-OCR text-line orientation classifier and the PP-OCRv6 Small recogniser (weights
stored as 16-bit floats), **bundled** (models inside the app, never downloaded at runtime; mobile
builds have no network permission, `ARCH-104`) and run with ONNX Runtime on the CPU, the detector also
on the NPU or GPU of phones where that proves faster (`ARCH-201`); the apps depend
on neither ML Kit nor Apple Vision. Every recognised character carries the recogniser's next-best
readings (up to 8, best first), which the review offers as alternatives for that character, without those
that are not dataset characters and otherwise in the recogniser's order (no re-ranking by frequency, as for
handwriting, `HW-032`). Web:
the same PP-OCR ONNX models run locally in a worker with ONNX Runtime Web.
The models and runtime are downloaded on first use of OCR. These downloads and version checks carry no
user data (`CAM-134`). The 20 s timeout of `CAM-050` covers recognition only, never the model
download.

`CAM-052` `[MUST]` The recognition result is a list of **lines**. Each line has:
- `text` — the concatenation of its symbol texts, **not** the platform's line text. Platform line text
  joins elements with spaces and would desynchronise character offsets from geometry.
- `quad` — four corner points in clockwise order from top-left, in upright-image pixels (falls back to
  the axis-aligned bounding box when corner points are unavailable).
- `outline` — for a line that bends (print around a bottle), the closed polygon around it; `quad` is then
  the straight rectangle around the whole line. Such a line is flattened along its curve before it is read.
  Where the detector joins several lines into one region (large print, a page at an angle, a title whose
  rows touch), the region is taken apart and also looked at again by itself, turned level and scaled to the
  size of its characters; the second reading replaces the first only when it reads clearly more. A board set in columns
  keeps the first.
- `vertical` — whether the line is read top to bottom. A board set in columns whose characters also line up
  as rows (a menu board) is listed as one vertical line per column, left to right, when its characters are
  clearly closer together down the columns than along the rows.
- `chars` — one entry per recognised symbol: its text (usually one Hanzi, possibly a surrogate pair or
  rarely a multi-glyph cluster), its UTF-16 start offset into `text`, and its quad.
- `hasHanzi` — whether the line contains any Hanzi (`GLB-001`).

`CAM-053` `[MUST]` When a recogniser returns elements without symbols (a real ML Kit behaviour for
some CJK outputs), fall back to per-code-point splitting of the element text sharing the element's
quad. Never drop the line.

`CAM-054` `[MUST]` Lines with no characters are dropped. If no surviving line contains Hanzi, show the
inline message `No Chinese text found. Retake to try again.` while still displaying the image.

`CAM-055` `[MUST]` Each recognised line's text is analysed into word segments (`TXT-010`) so its
characters are tappable. Analysis failure for one line leaves that line untappable (rendered as plain
muted text) without failing the whole capture.

`CAM-056` `[MUST]` Recognition failure shows `Unable to recognize text` (plus detail) and, for a
timeout with nothing read, `Text recognition timed out. Try a smaller or clearer image.` The image
stays on screen. A timeout after some lines were read keeps them and shows `Stopped at the time limit.
Small text may be missing.` for six seconds.

`CAM-057` `[MUST]` Because analyses are scoped to a data generation (`GLB-044`, `TXT-016`), replacing
the dataset while a capture is on screen must **re-run** the analysis against the new dataset (the
raw image and recognition result are dataset-independent). Taps are ignored until the re-analysis
completes.

`CAM-134` `[MUST]` **Web recognition model** (`GLB-035`, `ARCH-197`, `DATA-196`; budgets `PERF-059`):
- **Delivery.** The model and runtime set (~31 MB uncompressed) is not part of the app shell. It is downloaded from `szdict.com`
  on the **first use of OCR** — the first time the OCR destination is opened — off the UI thread,
  verified against the SHA-256 in the model manifest, and **stored for offline use** in persistent
  browser storage (OPFS or Cache Storage, like the dataset, `ARCH-145`).
- **Download state.** While no verified model is stored, the review phase shows, in place of the
  recognition spinner, `Downloading text recognition… 45%` with progress (the size reported by the manifest is stated); the capture and input controls stay usable, and an image supplied meanwhile is recognised
  as soon as the model is ready. A failed download, or opening OCR offline before the first download,
  shows a message with the download size and connection guidance
  with `Retry` (`GLB-034`); the image stays on screen and the rest of the app is unaffected.
- **Versioning.** The manifest carries the model version and its SHA-256. When online, opening the
  OCR destination fetches the manifest (at most once per session); if the published version equals
  the stored one, nothing is downloaded; if it changed, the new model is downloaded in the
  background, verified, and swapped in atomically for the next recognition, the stored model staying
  in use until then. A failed check or download keeps the stored model and shows nothing. Offline,
  the stored model is used without any check.
- **Integrity.** A model whose hash does not match is discarded and never loaded; a stored model that
  fails to load is deleted and re-downloaded as on first use.
- **Loading.** The model is loaded off the UI thread when needed and may be released when the
  destination is left or under memory pressure (`CAM-092`); reloading reads the stored copy, never
  the network.

---

### 6. Review phase

`CAM-060` `[MUST]` A translucent result header pinned to the top holds:
- a primary action: `Retake` (source = camera, returns to the live feed) or `Pick new image`
  (source = gallery), plus, for source = gallery, a `Camera` action returning to the input screen
  (the live feed, `CAM-133`), hidden when the device has no camera (`CAM-015`);
- the new `Save photo` action (`CAM-072`);
- a two-segment `Image` / `Text` view toggle.

Dropping or pasting an image during review replaces the capture (`CAM-130`).

`CAM-061` `[MUST]` It is translucent, without a line or shadow under it: the text list shows through as it scrolls beneath.

#### 6.1 Image view

`CAM-062` `[MUST]` The image is displayed fit-centre on black, with the recognition overlay drawn in
the same transform:
- each line uses a black outer stroke and a white inner stroke along its box, or its outline when it
  bends. Idle lines are composited at 50%
  opacity. Hovered and selected lines are fully opaque, and the selected line has additional padding
  around the original line and the selected character's outline.
- the selected character has a rounded, fully opaque black-and-white outline with a clear interior.
  Its uncertainty marker is hidden while selected. Stroke widths stay constant on screen while zooming.

`CAM-063` `[MUST]` Pinch-to-zoom between 1x and 8x with pan. The pinch centroid stays stationary.
Translation is clamped so the image always covers the viewport (no rubber-band gaps).

`CAM-064` `[MUST]` Outside an overlapping selection, double-tap toggles between 1x and 2.5x,
zooming toward the tapped point.

`CAM-065` `[MUST]` A single tap maps the view point back through (pan, zoom, fit-scale, letterbox) to
image pixels and hit-tests the recognised symbols:
- a line contributes the symbol containing the point (including rotated quads) or, if its line box
  covers the point, its nearest symbol centre within 24 dp on screen. Without an overlap, direct
  symbol hits win in reading order, followed by the nearest centre within 24 dp.
- with multiple candidates, direct hits rank first, then nearer centres, with ties in OCR reading
  order. Repeated taps within 8 dp of the original point cycle through the fixed list and wrap around.
  The compact sheet offers a next-overlap action when it can cover the tapped point.
- whitespace-only symbols are skipped. A symbol's selectable offset is its first non-whitespace code point.
- the photo marks the selected symbol, and for a letter of an English word the **whole word** (its letters,
  with an apostrophe or hyphen between two of them). The selection itself stays that one letter: the sheet
  shows its other readings to correct a misread letter, and stepping through the letters of the word
  changes the sheet but neither the mark nor the picture's position.

`CAM-066` `[MUST]` Selecting a character opens the word-candidate sheet for that (line, offset)
(`TXT-040`). The selection highlight moves immediately, before the lookup resolves. The bottom
navigation hides while the sheet is open and returns when it closes.

`CAM-067` `[MUST]` Stepping to the previous/next character from the sheet header moves to the nearest
covered character (`GLB-058`, `TXT-033`) in reading order, crossing line boundaries, and also
**animates the image pan** (220 ms) so the newly selected glyph is centred in the viewport.

`CAM-068` `[MUST]` Zoom and pan reset when the image changes.

#### 6.2 Text view

`CAM-069` `[MUST]` A vertical list of cards:
- first, when any text was recognised, an `All text` card with the concatenation of all line texts
  (newline-joined) and the sentence action row (play / translate / copy, `MED-020`; translate is the
  external hand-off of `MED-030`…`MED-033`);
- then one card per line: the line rendered as an interactive segmented passage (word-boundary
  underlines per `show_boundaries`, tone colours per `GLB-066`, interlinear readings, tappable
  characters — `TXT-030`, `TXT-032`, `TXT-034`), or plain muted text when the line could not be
  analysed; each with its own sentence action row.

The `All text` card's action row ends with the script-conversion split button (`CAM-135`).

`CAM-140` `[MUST]` **Read aloud.** A pill at the bottom right of a reviewed photo, over the image and the text view, starts at the
selected word (`Read from 树根`) or at the beginning, and holds the speed. While it reads it has the sentence before,
pause and the next one; the sentence is tinted and the voice's place marked (`MED-102`), on the image too. Tapping the speed opens the settings of `SET-032`…`SET-035`,
with the Chinese and the English voice whatever the photo shows; each sentence is read by the voice of its language (`MED-112`).
Leaving OCR or the app pauses it; a new photo ends it.

`CAM-070` `[MUST]` Selecting a character in the text view opens the same sheet. Stepping moves to the
nearest covered character (`GLB-058`, `TXT-033`) in reading order across lines, skipping lines with no
covered character, and scrolls the list to the owning line, offset by the header height. A direction
is disabled when no covered character exists in any line in that direction.

`CAM-135` `[MUST]` **Script conversion of the recognised text** (`GLB-009`, `TXT-081`…`TXT-084`). The
split button of `TXT-081` sits to the right of the `All text` card's actions (play / translate /
copy) and applies to the whole capture:
- detection (`TXT-082`) runs on the concatenated recognised text; the dialog (`TXT-083`) is the same;
- when converted, every line card and the `All text` card show the converted text, each line
  converted separately (line boundaries are kept) and re-analysed (`CAM-055`, `TXT-084`) with
  boundaries, tone colours and readings; the sentence actions use the displayed text;
- the recognition result keeps the original text; the **Image** view and its overlay always use the
  original recognised lines and their analysis, since the geometry belongs to them; conversion is
  shown in the Text view only;
- converting, `Show original`, changing the options and switching between `Image` and `Text` while
  converted close the word-candidate sheet and clear the selection (`GLB-009`);
- the conversion state is part of the retained capture state (`CAM-008`), reset when the capture is
  replaced (`CAM-003`), and re-applied when the analysis re-runs after a dataset change (`CAM-057`).

#### 6.3 Save the captured image — NEW

`CAM-071` `[MUST]` The user can save the captured photograph to the device's **user-accessible photo
library / gallery**, so it survives app uninstall. App-private storage is not acceptable.

`CAM-072` `[MUST]` A `Save photo` action in the review header performs the save. It is:
- enabled only when the image came from the camera (there is nothing to save for an image already in
  the library, and for a shared image the app is not the owner);
- shown as a progress state while writing;
- confirmed with a brief inline confirmation (`Saved to Photos` / `Saved to Gallery`);
- reported inline on failure (`Could not save the photo.`) with the action still available to retry;
- idempotent for one capture: after a successful save the action shows a saved state and does not
  write a duplicate.

`CAM-073` `[MUST]` The saved image is the **original captured photograph**, not the 2560 px working
image used for analysis (`CAM-026`): full captured resolution, with sensor rotation applied (or
recorded as orientation metadata) and no OCR boxes, no segmentation underlines, no selection
highlight, and no UI overlay of any kind. The overlay exists only in the view layer.

`CAM-074` `[MUST]` The original capture is held as the camera's **encoded** output (in memory or in an
app-private cache file), never as a second decoded bitmap, and is deleted when the capture is
replaced, when a new capture starts, or when the process ends. It is never shared or logged.

`CAM-075` `[MUST]` Platform mechanics:
- **Android**: insert into `MediaStore.Images` under `Pictures/<AppName>/` with `IS_PENDING` during the
  write, JPEG at quality 92 (or the platform's lossless capture format when available), a
  timestamp-based display name, and correct `DATE_TAKEN`. No permission on API 29+; on API 26–28
  (the minimum is API 26, `PROD-025`) use the legacy path with the `WRITE_EXTERNAL_STORAGE`
  declaration scoped to `maxSdkVersion 28` (`CAM-017`).
- **iOS**: `PHPhotoLibrary` add-only request (`addOnlyAccessLevel`), creating an asset in the user's
  library; if the user has previously denied add access, show the failure message with a
  `Open Settings` affordance.
- **Web**: there is no photo library; `Save photo` saves the original capture as a JPEG **file
  download** through the browser (timestamp-based file name), confirmed with `Photo downloaded`.
  Auto-save does not exist on Web (`CAM-080`, `SET-084`).

`CAM-076` `[MUST]` The save never blocks the UI thread and never blocks OCR.

#### 6.4 Auto-save setting — NEW

`CAM-080` `[MUST]` A persisted boolean setting, default **off**, labelled `Save photos to gallery`
with the helper text `Automatically save pictures you take in the app.` It lives in Settings
(`SET-010`), on Android and iOS only; the switch is absent on Web (`SET-084`).

`CAM-081` `[MUST]` When enabled, every **camera** capture is saved automatically, immediately after
capture, without further interaction. Picked and shared images are never auto-saved.

`CAM-082` `[MUST]` With auto-save on, the manual `Save photo` action shows the already-saved state for
that capture rather than offering a duplicate write.

`CAM-083` `[MUST]` The first auto-save on iOS may trigger the system add-only permission prompt. If it
is denied, auto-save is reported inline once per capture, the setting stays on, and the manual action
remains available. The app must not silently drop saves.

`CAM-084` `[MUST]` Auto-save failures must never block or delay showing the recognition result.

---

### 7. Lifecycle and background behaviour

`CAM-090` `[MUST]` Backgrounding during the capture phase releases the camera; returning rebinds it and
re-checks permission (`CAM-013`) and re-applies the flash state (`CAM-038`). Leaving the destination
behaves the same way (`CAM-008`). On Web, "backgrounded" means the page is hidden
(`visibilitychange`): the media stream's tracks are stopped, so the browser's camera indicator turns
off, and a new stream is opened when the page is visible again.

`CAM-091` `[MUST]` Backgrounding or leaving the destination during the review phase keeps the image
and the recognition result; returning shows them without re-running OCR.

`CAM-092` `[MUST]` The recogniser is closed when the owning state holder is destroyed.

`CAM-093` `[MUST]` The working bitmap must be retained across configuration change and destination
switches without being re-decoded, and must be released as soon as its capture is replaced or
discarded (`CAM-003`).

---

### 8. Back navigation

`CAM-100` `[MUST]` Precedence within the OCR destination (`PROD-056`):
1. an open word-candidate sheet dismisses;
2. reviewing a capture (any source), or a picker/share/drop/paste decode spinner or error, returns to
   the input screen (the live feed, `CAM-133`), discarding that capture;
3. on the input screen, back follows the general precedence of `PROD-056` (ultimately the platform
   default).

---

### 9. Platform differences

| Concern | Android | iOS | Web |
|---------|---------|-----|-----|
| OCR destination | Required | Required | Required (`PROD-022`, `PROD-052`) |
| Input methods (`CAM-130`) | camera, pick, drop, paste | camera, pick, drop, paste | camera, pick, drop, paste |
| Recogniser | Bundled PP-OCR models via ONNX Runtime | Bundled PP-OCR models via ONNX Runtime | Same PP-OCR models via ONNX Runtime Web in a worker (`CAM-051`) |
| Recogniser delivery | inside the app | system framework | ~2.61 MB download on first OCR use, stored offline, versioned by manifest (`CAM-134`) |
| Camera | CameraX | AVFoundation | `getUserMedia`, browser permission prompt (`CAM-010`) |
| Tap to focus | supported where the device meters | supported where the device meters | only where the browser exposes focus constraints (`CAM-034`) |
| Flash | `Off` / `Auto` / `On` / `Flashlight` (`CAM-036`) | `Off` / `Auto` / `On` / `Flashlight`, per active lens | only the supported ones: `Flashlight` (torch), `Auto` / `On` (fill light); else hidden (`CAM-037`) |
| HDR capture | Viewfinder toggle when the active lens supports the CameraX HDR extension | System-managed still capture | Browser-managed still capture |
| Lens selector (`CAM-028`) | physical rear lenses (logical camera, separate cameras) + `Front`; one rear lens: `Back` / `Front` | virtual device lenses + `Front`; one rear lens: `Back` / `Front` | video inputs by name (front included) |
| Image picker | Photo Picker; document picker for files (no permission) | PHPicker; document picker for files (no permission) | file input `accept="image/*"` |
| Drag and drop (`CAM-131`) | `DragAndDropPermissions` (split screen, freeform, ChromeOS) | `UIDropInteraction` (Split View, iPad) | HTML drag and drop |
| Paste (`CAM-132`, no button) | `ClipboardManager` image clip; Ctrl+V; long-press edit menu | `UIEditMenuInteraction` / paste key command; Cmd+V | document `paste` event; Ctrl/Cmd+V |
| Save to library | MediaStore (`Pictures/<App>/`) | PHPhotoLibrary add-only | file download (`CAM-075`) |
| Save permission | none (API 29+); `WRITE_EXTERNAL_STORAGE` `maxSdkVersion 28` (API 26–28) | add-only usage description | none |
| Auto-save setting | yes (`CAM-080`) | yes | absent (`SET-084`) |
| Share-image target | `ACTION_SEND` `image/*` (`SET-054`) | none in v1 (`Q-042`) | none |
| Launcher shortcut | static shortcut | Home Screen quick action | none (`SET-053`) |

`CAM-110` `[MUST]` The camera, picker, drop target, image clipboard, recogniser (with, on Web, its
model store, `ARCH-197`) and photo-library writer are each behind a small platform-abstraction port
so shared UI and state code are identical across platforms (`ARCH-090`). Script conversion is shared
code (`ARCH-196`), not a port.

---

### 10. Edge cases (all `[MUST]`)

`CAM-120` A capture with no recognised text still shows the photo, the `No Chinese text found` message,
and the working `Save photo` action. The message is not shown for a photo with English words of the
dictionary (`TXT-090`), which can be tapped.

`CAM-121` Rotated or skewed text: quads are non-axis-aligned; containment uses the quad's winding so
hit-testing still works.

`CAM-122` A recognised symbol without geometry is ignored for hit-testing but still contributes its
text to the line and to the text view.

`CAM-123` Non-Hanzi symbols (Latin, digits, punctuation) and uncovered Hanzi are selectable by tap —
the sheet shows `No dictionary entry` or the `「X」 appears in` list (`TXT-022`, `TXT-023`) — but
stepping skips them (`GLB-058`).

`CAM-124` A very large image (over the cap) is downscaled before recognition; overlay coordinates are
in the downscaled space, so overlay and image always agree.

`CAM-125` Tapping between two lines selects the nearest symbol within slop, or nothing at all.

`CAM-126` Rapid taps keep only the latest lookup (`GLB-040`).

`CAM-127` A capture arriving after the camera has been released (destination left or app backgrounded)
is discarded.

`CAM-128` Saving the same capture twice is prevented (`CAM-072`); saving after a retake saves the new
capture.

`CAM-129` If the photo library is full or unavailable, the save fails with the inline message and the
app continues normally.

## Handwriting input

Handwriting is an **in-app** input method for the Search field and the Reading field on Android, iOS
and Web. It is not a system-wide input method (`PROD-030`), and it is an input *method*, not a query
type: what it inserts is ordinary text, classified like typed text (`SRCH-001`).

---

### 1. Availability and the input-method button

`HW-001` `[MUST]` Handwriting is available in the Search field (`SRCH-090`) and the Reading field
(`TXT-050`) on Android, iOS and Web, in both dictionary modes.

`HW-002` `[MUST]` The current input method is one global value, `keyboard` or `handwriting`, shared by
both fields and persisted across launches as `input_method` (`SET-019`, default `keyboard`).

`HW-003` `[MUST]` **Input-method button.** An icon button is in the Search field and the first
Reading action row. Its icon shows
the method a tap switches **to** (a pen while the keyboard is current, a keyboard while handwriting is
current), labelled `Switch to handwriting` / `Switch to keyboard`. **Every tap** switches the current
method to the other one, persists it, focuses the field and **shows** the new method — the soft
keyboard, or the handwriting sheet with the soft keyboard suppressed — opening it even when nothing
was visible before.

`HW-004` `[MUST]` **Tapping the text field shows the current method**: with `keyboard`, the soft
keyboard; with `handwriting`, the handwriting sheet, with the soft keyboard suppressed. The field keeps
focus, a visible caret, cursor placement and text selection in both methods.

`HW-005` `[MUST]` A hardware keyboard keeps working while handwriting is the current method; typed
characters are inserted as usual.

`HW-006` `[MUST]` The clear action of a field re-focuses it and re-shows the current method
(`GLB-059`, `SRCH-121`): the handwriting sheet when the method is `handwriting`.

---

### 2. The handwriting sheet

`HW-010` `[MUST]` A standard **non-modal** bottom sheet, `panel` coloured, capped at the same width as
the word-candidate sheet (`GLB-067`), with **no drag handle** and no drag-to-resize, and an `X` close
icon button at its top-trailing corner. Content behind it stays interactive (the field, results, the
passage).

`HW-011` `[MUST]` Contents, top to bottom:
- the **candidate row**: a horizontally scrolling row of candidates, best first, the first visually
  emphasised; empty while there is no ink; plus the close button;
- the **writing pad**: a framed area filling the sheet width, with a faint centre guide; in a portrait
  window it is nearly square (90% of its width, at most 380 dp), otherwise lower (62%, at most 250 dp);
- a control row: `Undo stroke`, `Clear` (removes all ink), and `Delete` — a backspace key that
  deletes the character before the cursor in the field (or the selection), so the user can correct
  text without switching to the keyboard.

`HW-012` `[MUST]` The pad accepts finger, stylus and mouse input and draws ink in `fg` as the pointer
moves. A stroke ends on pointer up; each finished stroke triggers recognition of the whole current
ink.

`HW-013` `[MUST]` The candidate row shows up to 10 candidates after filtering and re-ranking
(`HW-032`). Candidates scroll beneath the keyboard and close buttons, fading at both edges.
A candidate may be one character or several, when the user wrote several.

`HW-014` `[MUST]` `Undo stroke` removes the last stroke and re-recognises; `Clear` removes all ink and
candidates. Both are disabled when the pad is empty. `Delete` is enabled when there is text before
the cursor (or a selection); it edits the field only and leaves the ink untouched, and the edit
triggers search or analysis like any other edit.

`HW-015` `[MUST]` Tapping a candidate inserts it at the cursor (replacing any selection), clears the
pad, keeps the field focused and the sheet open, and triggers the normal per-keystroke search
(Search) or automatic analysis (Reading, `TXT-051`) exactly as typing would. A candidate commit is
never subject to the coalescing window (`GLB-043`).

`HW-016` `[MUST]` **Ink is never committed automatically.** The app never inserts a candidate by
itself — not the top candidate after a pause in writing, not when the user starts writing another
character, and not when the sheet closes. Text enters the field only when the user taps a candidate
(`HW-015`). Strokes written after a pause are added to the same ink and recognised together, so
writing several characters yields multi-character candidates (`HW-013`). Ink stays until a
candidate is tapped, `Clear` is used, or the sheet is closed (which discards it, `HW-024`).

---

### 3. Interplay with the screen

`HW-020` `[MUST]` Opening the word-candidate sheet (for example by tapping a passage character in
Reading or Search) **hides** the handwriting sheet, keeping its ink; closing the word sheet restores
it. The hide is programmatic and is not a dismissal (`TXT-045`). Only one of the two sheets is
visible at a time.

`HW-021` `[MUST]` The content behind is bottom-inset by exactly the visible sheet's height
(`TXT-044`); the soft keyboard is never shown together with the handwriting sheet.
In short windows, the writing pad shrinks so the search field remains visible below the status bar
and the sheet controls stay clear of the navigation bar and display cutouts.

`HW-022` `[MUST]` The primary navigation hides while the handwriting sheet is visible, as it does for
the soft keyboard (`GLB-059`, `GLB-073`, `SRCH-123`).

`HW-023` `[MUST]` Back order (`PROD-056`): an open word sheet closes first (restoring the handwriting
sheet); then the handwriting sheet closes; then the general precedence continues.

`HW-024` `[MUST]` The handwriting sheet closes, discarding its ink, on: the `X` button, back,
switching destination (`PROD-055`), opening an entry from results (the field drops focus, `GLB-059`,
`SRCH-122`; returning does not reopen it), switching to the keyboard (`HW-003`), and a dictionary mode
or script change. Closing it does not change the persisted input method.

`HW-025` `[MUST]` Rotation and configuration change keep the sheet's visibility and its ink
(`GLB-050`).

---

### 4. Recogniser

`HW-030` `[MUST]` Recognition is behind the `HandwritingRecognizer` port (`ARCH-093`) and uses the
**ML Kit Digital Ink Recognition** model:
- **Android and iOS:** the model weights are bundled in the app; there is no download and no network
  request.
- **Web:** a repackaged version of the same model is downloaded **lazily**, the first time the sheet
  is opened, then cached in persistent browser storage and verified by hash; later opens work
  offline. While it loads the pad shows `Loading handwriting…` with progress; on failure it shows
  `Handwriting is unavailable. Check your connection and try again.` with `Retry`, and the keyboard
  remains usable (`GLB-034`, `GLB-035`).

`HW-031` `[MUST]` The model is chosen by dictionary mode and script:

| Mode | Script | Model |
|------|--------|-------|
| Mandarin | Simplified | simplified Chinese |
| Mandarin | Traditional | traditional Chinese |
| Cantonese | Traditional | Hong Kong (traditional, with Cantonese characters) |
| Cantonese | Simplified | simplified Chinese |

A mode or script change switches the model and clears the ink.

`HW-032` `[MUST]` Candidate post-processing: the recogniser is asked for more candidates than are
shown. Hanzi candidates are filtered against the active dataset and keep the recogniser's order; they
are not re-ranked by character frequency. Single digits emitted by the model remain eligible. When
the model emits both standard and full-width forms of a digit, only the higher-scoring form is kept.

`HW-033` `[SHOULD]` Up to 20 characters before the cursor are passed to the recogniser as writing
context where the model supports it.

`HW-034` `[MUST]` Recognition runs off the UI thread and is latest-only per ink state (`GLB-040`): a
result computed for an older stroke set is never shown. Budget: `PERF-058`.

`HW-035` `[MUST]` The model is loaded on first open of the sheet (off the UI thread, with the loading
state of `HW-030` if it is not ready) and may be released under memory pressure or when the app is
backgrounded; it is reloaded on next use.

`HW-036` `[MUST]` A recogniser failure shows an inline message in the pad; typing via the keyboard is
unaffected.

---

### 5. Privacy and accessibility

`HW-040` `[MUST]` Strokes and ink are never logged, persisted or transmitted (`GLB-090`, `GLB-092`).
On Web the model download is the only network request handwriting makes and carries no user data.

`HW-041` `[MUST]` Labels (`GLB-080`): `Switch to handwriting`, `Switch to keyboard`,
`Close handwriting`, `Undo stroke`, `Clear writing`, `Delete`, the pad `Handwriting area`; each
candidate is announced as its text with its position (`Candidate 1 of 8`).

---

### 6. Platform differences

| Concern | Android | iOS | Web |
|---------|---------|-----|-----|
| Availability | Search, Reading | Search, Reading | Search, Reading |
| Model delivery | bundled in the app | bundled in the app | lazily downloaded on first open, cached |
| Soft keyboard suppression | IME not shown for the focused field | empty input view | `inputmode="none"` |

## Voice transcription

**Android and iOS only.** Voice is a primary destination on mobile; Web omits it entirely
(`PROD-022`, `PROD-023`). It transcribes Mandarin and English speech live and turns the
transcript into an interactive passage: segmented, tone-coloured, with readings, every Hanzi tappable.

---

### 1. Destination

`VOICE-001` `[MUST]` Voice, named **Subtitles** in the app (user decision 2027-01-02), is a primary destination (`PROD-050`) on Android and on every supported
iOS version (the iOS minimum is 26, `PROD-025`). On Web the destination, its route and any entry
point are absent; its route falls back per `GLB-112`.

`VOICE-002` `[MUST]` On windows that fit two panes, Voice uses the left pane for the transcript
and the right pane for entry details. The word choices float over the layout (`TXT-040`). Voice
opens in this layout before a word is selected. The toolbar puts an icon-only microphone or
Stop control at the start and pronunciation, Copy, Clear, and script conversion at the end.
The recording control keeps its tap target in place while its icon and circular background
scale and fade. iOS shows the three spoken-language choices together below the toolbar.
The transcript scrolls below the toolbar. Voice shows preparation, download, or error status
when necessary and preserves the existing transcript while a new language is prepared.

`VOICE-003` `[MUST]` On iOS and Android, Voice starts listening when opened by default.
Settings offers `Start listening when Subtitles opens`. With the preference off, the microphone
button starts listening. Stop ends the current recording. The control has an accessible
`Start listening` or `Stop listening` label. Leaving Voice or backgrounding the app stops capture.

---

### 2. Microphone permission

`VOICE-010` `[MUST]` The microphone permission (Android `RECORD_AUDIO`; iOS
`NSMicrophoneUsageDescription`, `CAM-017`) is requested **lazily**, when Voice first starts, either on entry with auto-start enabled or on
a tap of the microphone button. App launch alone does not request microphone permission.

`VOICE-011` `[MUST]` Denial handling reuses the camera patterns and the shared rationale component
(`CAM-011`…`CAM-014`, `ARCH-101`): after a denial the transcript area shows a microphone icon, the
rationale `Microphone access is needed to transcribe speech. Audio never leaves your device.`, and
`Try again` (soft denial) or `Open app settings` (permanent denial); permission is re-checked on every
resume.

`VOICE-012` `[MUST]` If the microphone cannot be opened (in use by a call or another app, no input
device), the status line shows `The microphone is unavailable right now.` and the button returns to
`Start listening`.

---

### 3. Recogniser and model

`VOICE-020` `[MUST]` Speech recognition is behind the `SpeechRecognizer` port (`ARCH-095`), fed by the
`AudioCapture` port (`ARCH-094`, 16 kHz mono PCM). Android uses the int8 Mandarin–English
streaming Paraformer with sherpa-onnx. iOS uses the on-device `SpeechAnalyzer` with
`SpeechTranscriber`, falling back to `DictationTranscriber` for unsupported devices or locales.

`VOICE-021` `[MUST]` The model is the **only asset delivered after install** on mobile; every other
asset is installed with the app (`PROD-070`). Delivery per build: an on-demand Play Asset Delivery
pack on Google Play, inside the APK for direct downloads, and system-managed Speech assets on iOS
(`VOICE-095`). The download is performed by Google Play or by the system; the app itself
makes no network request for it, and recognition never uses the network. Size: `PERF-073`.

`VOICE-095` `[MUST]` **Voice model download state.**
- **Google Play build:** Voice checks the pack state on entry. It requests the pack through Play
  Asset Delivery after the user taps `Download model`. The download panel states the download size (`Voice transcription needs a one-time download of {size}.`, with the size reported
  by Play) and shows progress (`Downloading voice model… 45%`). When Play holds the download on
  mobile data (packs over 200 MB wait for Wi-Fi), the panel shows `Waiting for Wi-Fi` with
  `Download now`, which opens Play's own confirmation dialog; the app never bypasses it. Play's
  foreground-service permissions are allowed for this flavour only (`ARCH-107`); no `INTERNET`
  permission is added.
- **iOS:** use Speech `AssetInventory` to check the chosen locale on entry or on language change.
  A missing asset offers `Download model`. Apple’s Speech API reports progress without a documented
  byte count, so Voice shows a percentage when available. Each approved locale has its own request.
  Switching languages or leaving Voice leaves all requests running. On re-entry, Voice can observe
  a system download already underway. iOS schedules, stores, and shares the assets.
- **Direct APK:** the model is inside the APK; there is no download state.
- A failed or cancelled download shows `Could not download the voice model.` with `Retry`
  (`GLB-034`). Leaving the destination does not cancel a download in progress; returning shows its
  current state. If the platform later removes the pack (for example after app data is cleared), the
  destination returns to the download panel.
- Settings shows the same state and can delete the pack (`SET-036`).
- Once the pack is installed the model loads as in `VOICE-022`. The rest of the app never waits for
  or depends on the pack (`GLB-035`). The download carries no user data (`GLB-090`).

`VOICE-022` `[MUST]` Once the model is on the device, it is loaded off the UI thread when the
destination is opened, and released when the user leaves it (`VOICE-061`). If start is tapped
before loading completes, the status shows `Preparing…`; captured audio is buffered in memory and
recognised once the model is ready. Budgets: `PERF-057`.

`VOICE-023` `[MUST]` A missing or corrupt model in the direct APK, or a missing or corrupt pack in
the Play build configuration, is a **build error** (CI checks it). On Play and iOS assets that
need downloading use the state in `VOICE-095`. If loading an
installed model nevertheless fails at runtime, the destination shows
`Voice transcription is unavailable.` and the rest of the app is unaffected (`ARCH-122`).

`VOICE-024` `[MUST]` Android uses greedy search and appends live text within an utterance. Apple
Speech can revise live text before it commits, so invalidate the affected live analysis and
selection when the underlying text changes.

`VOICE-025` `[MUST]` Android commits after about 1.2 s of trailing silence. Speech that goes on is divided
at the first pause of 0.2 s after 15 s, so that no cut falls into a word; 25 s is the limit.
The last character must not be lost with the end of the utterance: the streaming model writes a character once enough sound has been
weighed for it, which at the end of an utterance is mostly not reached. Before the utterance is
closed the recogniser hears a short quiet hum and silence, which completes that character; an
interjection the hum itself brings about is left out. (Of 50 test sentences 44 lost their last
character without this, 6 or 7 with it.) `Stop` keeps the microphone open 0.3 s more.
iOS commits at Apple Speech’s final result boundaries. Stopping runs the recognizer to the end
of the captured audio and commits any final text.

`VOICE-026` `[MUST]` Android keeps automatic Mandarin–English recognition. iOS offers Mandarin,
Cantonese, and English, defaulting to Mandarin on first launch. A change to dictionary mode in
Settings sets the recognition language to match once. A subsequent Voice choice is saved until
the next change. During recording, changing language finalises the current segment and resumes
when the selected language is ready. Analysis uses the active dictionary dataset.

---

### 4. Transcript

`VOICE-030` `[MUST]` The transcript is an ordered list of **committed utterances** plus at most one
**live utterance**. Each utterance is one line. iOS may include punctuation returned by Apple Speech.

`VOICE-031` `[MUST]` Positions within committed utterances stay valid until the transcript is
cleared. Positions within iOS live text may be invalidated when the recognizer revises it.

`VOICE-032` `[MUST]` A committed utterance is analysed **once** (`TXT-010`, `HANZI` run mode) when it
is committed, and its analysis is frozen. It is re-analysed only when the dictionary mode, script,
transcript conversion (`VOICE-096`) or data generation changes (`GLB-044`), in which case every
utterance is re-analysed.

`VOICE-033` `[MUST]` The live utterance is re-segmented, re-coloured and given readings on **every**
recogniser update and shown with segmentation underlines, tone colours and interlinear readings, never
muted or tentative. The line changes **once** per update: new characters appear together with their
analysis, and until then the line stays as it is, whole. An analysis that has begun is finished and
shown; of the updates that arrive meanwhile only the newest is analysed next.

`VOICE-034` `[MUST]` **Script.** The transcript keeps the recognizer’s output as its original. What is displayed is either the original or
its script conversion (`VOICE-096`), and analysis (segmentation, readings, tone colours, boundaries,
taps) always runs on the **displayed** text (`GLB-009`), so display offsets equal analysis offsets.
There is no separate per-segment or per-character display conversion. `Copy` uses the displayed
text.

`VOICE-035` `[MUST]` English words are displayed as recognised but are not analysed (`HANZI` run
mode, `TXT-011`); tapping them behaves as `TXT-023`.

`VOICE-096` `[MUST]` **Transcript script conversion** (`GLB-009`, `TXT-081`…`TXT-084`). The split
button of `TXT-081` sits to the right of the header actions and converts the whole transcript —
every committed utterance and the live one:
- **Default.** When the user's script for the active mode (`SET-011`) is **Traditional**, conversion
  is **on by default**: Simplified → Traditional (Hong Kong) (`s2hk`) in Cantonese mode, Simplified
  → Traditional (OpenCC standard) (`s2t`) in Mandarin mode, so the main action shows `Show original`.
  When the user's script is Simplified, the transcript shows the original and the main action offers
  `Convert to Traditional` (`TXT-082`). This replaces the earlier per-character OpenCC table.
- **User choice.** `Show original`, the main action and the dialog (`TXT-083`) override the default
  for the current transcript; the choice holds until `Clear` or the end of the session, after which
  the default applies again. A script or mode change re-applies the default unless the user has
  made a choice.
- **Live text.** Committed utterances are converted once, at commit, with the utterance's analysis
  (`VOICE-032`). The live utterance is converted on every recogniser update, before its re-analysis
  (`VOICE-033`); as phrases complete, already displayed characters of the live utterance may change
  (for example 干 → 乾 or 幹). The default configurations map code point for code point in practice,
  so a displayed position stays valid (`VOICE-031`). When a conversion changes the length (always
  possible with Taiwan with phrases), a selection in the live utterance whose offset no longer holds
  the same character is cleared and the sheet closes.
- **Sheet.** Toggling the conversion or changing its options closes the word-candidate sheet and
  clears the selection (`GLB-009`); recogniser updates under an unchanged conversion keep it open
  (`VOICE-041`).
- Conversion is computed off the UI thread within the live re-segmentation family (`VOICE-080`) and
  never delays audio capture or recognition (`VOICE-081`).

---

### 5. Interaction

`VOICE-036` `[MUST]` **Steady words.** A word that did not change keeps its place, its reading and its
underline while text arrives, with no frame without them. A tap opens the word that was under the
finger when it came down, whatever arrived before it lifted; the transcript does not scroll by itself
while a finger is on it.

`VOICE-040` `[MUST]` Each utterance is rendered with the shared passage renderer
(`TXT-030`, `TXT-032`) and interlinear readings (`TXT-034`, `TXT-035`). The list of utterances is
virtualised so long sessions scroll smoothly. Tapping any character, in a committed or the live utterance, opens the
word-candidate sheet (`TXT-040`) anchored by (utterance, offset).

`VOICE-041` `[MUST]` The sheet **stays open** while the transcript changes (exception in `TXT-045`):
when the live utterance holding the selection is re-segmented, the sheet keeps the selected
character and refreshes its candidates in place (`TXT-042`); committing that utterance keeps it as
well. When the recogniser revises the selected character itself, or a length-changing conversion
moves it, the selection moves to the character now in the same place: the old and new text are
aligned on their shared start and end; a character there keeps its place, and one inside the
rewritten span takes the same relative position in the replacement (the character before the span
when it was deleted), stepping to the nearest word character when that is a space or punctuation.
The sheet closes only when the utterance holding the selection disappears or has no word
character left, on `Clear`, and on the general triggers of `TXT-045`.

`VOICE-042` `[MUST]` Stepping (`GLB-058`, `TXT-033`) crosses utterances in transcript order and skips
uncovered characters; the live utterance's coverage is recomputed with each analysis, so a direction
may become enabled as speech arrives.

`VOICE-043` `[MUST]` While listening, the transcript keeps the live line in view, unless the user has
scrolled toward the start or has opened the word sheet — then nothing moves under the user, and a
`Jump to latest` control appears. Following resumes, with the sheet open or closed, when the user's
own scroll moves toward the end or comes to rest within about one line (48 dp) of the end, on
`Jump to latest`, and on every start of listening. Only the user's scrolling changes this, never
the transcript's own scrolling to the end. One quiet line with a beating dot stands under the last
line, or where the first one will be, from the tap on the microphone until it is off. Only its words change, `Preparing…`, `Listening…`,
`Stopping…`; then it fades away in its place. Nothing else says so elsewhere on the page.

`VOICE-044` `[MUST]` **Could also be.** Speech leaves open which of several words with one sound was
meant. The word sheet of a transcript has the same row as the camera's text: the word as
recognised, then up to eight others with the same syllables, tones aside, in the spoken language, of the
same length and at most four characters. They are ordered by how well the sentence reads with each (the
language model of `TXT-012`), the same tone counting for more; those that make no sense there are left
out, and with none left the row is hidden. A choice replaces the word in the transcript, which is
analysed again with the sheet open; the recognised word, marked with a dot, undoes it. A choice in
the live utterance holds as long as the recogniser hears the same there, and through conversion
(`VOICE-096`); `Clear` drops all.

`VOICE-045` `[MUST]` **Doubtful words.** A word of one or two characters in whose place a word of the same
sound reads clearly better has a dotted underline in the accent colour in place of its own: the sentence,
not the recogniser, which reports no doubt, says so. It is told of finished utterances only, so that no
mark comes and goes while someone speaks, and not of rare characters side by side, which are a name, nor in
a number, nor without the language model. Of right words about 1 in 30 is marked, of misheard ones 2 in 3. A choice of the user removes the mark. It hides nothing: the row
of `VOICE-044` is there for every word that has others.

---

### 6. Actions

`VOICE-050` `[MUST]`
- `Copy` copies the transcript as displayed, one line per utterance, including the live utterance.
- `Clear` empties the transcript, closes the word sheet and, if listening, continues with a fresh
  live utterance.

Both are disabled while the transcript is empty.

---

### 7. Lifecycle and audio

`VOICE-060` `[MUST]` The transcript is kept while switching destinations and across configuration
change within a session (`GLB-050`), and is **not** persisted across launches (`SET-014`).

`VOICE-061` `[MUST]` Leaving the destination stops listening (committing the live utterance) and
releases the audio capture and the model. Returning reloads the model but does not restart listening.

`VOICE-062` `[MUST]` Backgrounding the app, or an audio interruption (call, another app taking the
microphone or audio focus), stops listening immediately and commits the live utterance. There is no
background recording.

`VOICE-063` `[MUST]` Recording and playback are exclusive (`MED-002`): starting to listen stops any
pronunciation playback or TTS; while listening, play buttons (in the word sheet and elsewhere) are
disabled.

---

### 8. Privacy

`VOICE-070` `[MUST]` Audio exists only in memory while being recognised. It is never written to disk,
logged or transmitted. Transcripts are never logged or transmitted (`GLB-090`, `GLB-092`) and are not
persisted (`VOICE-060`).

---

### 9. Concurrency and performance

`VOICE-080` `[MUST]` Operation families (`GLB-040`): `voice transcription` (only the latest recogniser
output is rendered) and `live re-segmentation` (only the latest analysis of the live utterance is
applied); the word-candidate lookup family is shared with other passages. Analysis of a committed
utterance is never superseded by live updates.

`VOICE-081` `[MUST]` Audio capture runs on its own thread and must not drop frames under load;
recognition and analysis run off the UI thread.

`VOICE-082` `[MUST]` Budgets: model load, first partial result and the voice-session memory exception
— `PERF-057`; live re-analysis — `PERF-050`.

---

### 10. Edge cases (all `[MUST]`)

`VOICE-090` Silence only produces no utterance.

`VOICE-091` An utterance that is entirely English is shown as a line with no tappable words.

`VOICE-092` A mode or script change while listening re-analyses all utterances; listening continues.

`VOICE-093` Stopping and starting again appends to the existing transcript.

`VOICE-094` A selection in the live utterance survives that utterance's commit and the next
utterance's start.

---

### 11. Platform differences

| Concern | Android | iOS | Web |
|---------|---------|-----|-----|
| Destination | Required | Required | **Absent** |
| Audio capture | `AudioRecord` | `AVAudioEngine` | n/a |
| Model delivery | on-demand Play Asset Delivery pack, fetched on first open (Play) / inside APK (direct) | Speech framework assets prepared for the selected language through `AssetInventory` | n/a |
| Permission | `RECORD_AUDIO` | `NSMicrophoneUsageDescription` | n/a |

---

## Pronunciation practice

The learner says a word or a sentence, and the app tells which tone, consonant or vowel to work on, on the
device and without a network. Design: `design/pronunciation/PLAN.md` and its design page (2026-12-31).

### 1. Where it is

`VOICE-100` `[MUST]` Practice is offered on Android and iOS while the dictionary is the Mandarin one. On the Web and with
Cantonese nothing of it shows.

`VOICE-110` `[MUST]` The **Pronunciation** page has three parts, chosen at its top: `Sounds`, `Tones` and `Sentences`. It is a
detail route (`GLB-125`), opened from its card on the first page (`SRCH-116`).

`VOICE-111` *Removed 2027-01-02:* the transcript has the whole Subtitles page again; practice has a page of its own (`VOICE-110`).

`VOICE-112` `[MUST]` The **chart** has the consonants down and the vowels across, their names in view while it scrolls. It shows one
of the groups `a o e`, `i`, `u` and `ü` at a time, or the whole table from 1100 dp. A practised cell has the state of its last
reading as a colour **and** a mark. A syllable the app has no recording of (`lu` and `nu`, whose recordings were withdrawn) has no
cell. A tap plays the syllable and opens **the sound**: below 720 dp in a panel
over the chart, as high as what it shows, whose upper edge drags it down to close it, and which Back closes; from 720 dp beside
the chart; on a phone held sideways over the whole window (`VOICE-122`). The chosen cell stays in view, and
another one changes the sound. The sound is the layout of `VOICE-105` with a common word for the open tone, and under the mouth its
tones in a plain row, the open one underlined; a tap opens a tone and says it. A syllable without a common word can only be listened to.
Below it, on the same page, stand how to say each part and up to two characters (a tap opens the word sheet).

`VOICE-113` `[MUST]` The **mouth** is drawn from the side and moves with what is heard: its clock follows the position the
player reports, or the character a voice says it has come to, not the time since the tap. It is always in view and never cut off.
Dragging the timeline of `VOICE-105` moves it too. `½×` plays at half speed at the same pitch. With reduced motion one still position
stands for each syllable. It is a cut through a head, with a light and a dark version and without an eye or a skin colour
(`design/pronunciation/human.mjs`). The syllables of a word or a sentence follow each other without closing the mouth, and it stays closed at the end.

`VOICE-115` `[MUST]` **Tones** shows each tone as a band for seven of ten recordings with one line in it; a tap plays the next of four
syllables and draws its line. Under it stands a word for each pair of tones, which a tap plays and opens in the sheet (`VOICE-121`).

`VOICE-114` `[MUST]` **Sentences** keeps the last 50 sentences the learner typed (`SET-046`), each of which can be removed, above a few
of the app's own.

`VOICE-120` `[MUST]` The word page has a tab `SPEAK` (`ENT-030`) with the layout of `VOICE-105`. It is about one word of two characters or more:
the word of the page, and for a single character a common word that has the character; without one there is no tab. On this tab a swipe
belongs to the timeline and never turns to the next tab: the tabs are tapped.

`VOICE-121` `[MUST]` The actions of a sentence (`MED-020`, `TXT-136`) have `Practise saying it` where the sentence has 1 to 40 Hanzi. It opens
the practice sheet, the same for search, OCR, reading, own sentences and pairs of tones, and records at once; a pair of tones is
played first. Opened from the word sheet, Back returns to that.

`VOICE-122` `[MUST]` **On a phone held sideways** (below 480 dp high, at least 560 dp wide and wider than high) practice fills the whole window:
the mouth with its syllable, what to work on and the microphone on the left; the timeline with its scores, play and the speeds on the
right, where only this side scrolls. It is the same for the tab `SPEAK`, the sound of the chart and the practice sheet. Its close button
and Back lead to the tab `DICT`, the chart, or what the sheet lay over. Turning the phone keeps the word, the open sound and the place on the line.

### 2. Recording and scoring

`VOICE-101` `[MUST]` A recording ends by itself: after a short pause once the whole text was heard, else after a long one, or by
a tap. Nothing records until the learner taps a microphone.

`VOICE-102` `[MUST]` A text is scored **as it is spoken**: the changed tones of 不, 一 and of third tones in a row, light second syllables,
and readings of which either is accepted (这, 期, 谁). The usual one is shown.

`VOICE-108` `[MUST]` **Light syllables are forgiven.** In a word the light and the full tone are both right, also where the dictionary writes
the light one (the yǒu of 朋友, `speech.full` of `pronunciation.json`). The little words that are always light (的 了 着 吗 呢 吧 们 么 子 得 地)
are never called wrong for their tone. Said with a clear full tone they get a tip, `de can be lighter`, and still count as `Good`.

`VOICE-103` `[MUST]` A syllable is never judged alone, only in a word of two or more: alone, the scorer is not fair.

`VOICE-104` `[MUST]` A syllable is judged on three things, and all three are always shown: its **consonant**, its **vowel** and its
**tone**, each `Good`, `Could be better` or `Work on it` (user decision 2027-01-02: one line alone was too lenient). A syllable without a consonant has two. Each has a **score**
out of 100 that says the same as the word: `Good` 80 to 100, `Could be better` 60 to 79, `Work on it` below 60. A syllable is as good as its
worst part, and a text has the mean of its syllables, or no score while one of them was not said. No score is ever raised for kindness: a text below 80 in which
nothing was wrong says that it can be clearer. It talks about one syllable at a time, first the surest
mistake, then one that was not said, then what could be better, then a light word said heavily; a tap on another shows that one. `Could be better` is a hint, no mistake:
it says `qī sounded a little like chī`, a flashcard still counts as right (`CARD-015`), and a sentence of five syllables or more shows it only for a character that is tapped; until then its score has no colour. The headline names what was heard instead and how to make that sound or tone. A clear reading is called clear, not perfect.
A remark needs another sound that was heard and a **chance of a real mistake** above a line: `Could be better` from 20% for tones and 10% for consonants and vowels,
`Work on it` from 40% and 25%. The chance comes from how clearly the sound was heard, the other parts of its syllable and the rest of the text (`judge` in `model.txt`, learned by
`train/judge.py` of the shenzhen-pronunciation repository): one doubtful sound alone is seldom a mistake, and native speakers have them too. Doubt
that comes back counts towards practice only (`SET-046`).

`VOICE-109` `[MUST]` Where hardly anything fits a text of four syllables or more (a mean chance above 30%), something else was said: `That didn't
sound like this text` asks for a new recording, without a list of mistakes, and nothing is noted.

`VOICE-105` `[MUST]` **One layout everywhere** (user decision 2027-01-02, `design/pronunciation/round4.mjs`), from top to bottom: the mouth with the
syllable it is saying; the **timeline**: each syllable with its tone, its character and under it its consonant, vowel and tone; play,
the speeds `1×` and `½×`, and after a try the score and `You`, the learner's whole recording; what to work on, with buttons to hear that
syllable and how the learner said it; and the microphone, which is always in view. A text that fits stands still and the line
moves over it; a longer one slides under a line that stands still, with the whole sentence under it to jump in. The line can be
dragged either way, and the mouth follows. Before the first try the rows say what to say (`m`, `ei`, `2nd`) and the meaning stands where the
advice will be; the scores take the same places, and the learner's line is drawn over the native one. A tap on a syllable plays it: first the native speaker,
after a try the learner.

`VOICE-107` `[MUST]` Tones are drawn **close to the lines of a textbook**, bent a little where native speakers bend them, with a band for how far
native speakers stray (`design/pronunciation/curves.mjs`): no tone may look like another. The tone drawn is the
spoken one: a third tone before a third is a second.

`VOICE-106` `[MUST]` The microphone has one user: practice ends listening in Voice and waits until it is closed; playback, leaving the page and
the background end a recording (`VOICE-062`, `VOICE-063`). A recording stays in memory while its page is open and is never written
(`VOICE-070`).
