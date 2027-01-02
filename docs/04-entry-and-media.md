# 04 — Entry Detail and Media

## Entry Detail (word display)

Covers everything shown when the user opens a word. Read
[02 — Global Conventions](02-global-conventions.md) first. Search-result card presentation lives in
[03 — Search](03-search.md); this document owns the full word page and the shared card component's
data model.

---

### 1. Route model

`ENT-010` `[MUST]` Entry detail is a **stack of routes**. Each route has: an entry id, the
**dictionary mode** it renders in, a unique per-visit route key, the data-generation it was created
in, a request generation, and a content state of `Loading | Ready | Error`. A route's mode decides
which dataset its entry id, reads and nested lookups belong to (`GLB-044`). A route opened from the
app's own UI takes the user's persisted mode (`SET-010`); a route opened from a link takes the link's
mode (`GLB-110`, `ENT-093`); a route pushed from another route inherits that route's mode.

`ENT-011` `[MUST]` Selecting an entry pushes a route **immediately** in `Loading` state so the
transition starts on the same frame as the tap. When the data arrives, the route's content is
*replaced in place* — the route key, and therefore its saved state, does not change.

`ENT-012` `[MUST]` If the top route is still `Loading` when a new selection happens, the new route
**replaces** it rather than stacking on top of it (so a burst of taps cannot build a stack of
skeletons).

`ENT-013` `[MUST]` Selecting the entry that is already the top route is a no-op.

`ENT-014` `[MUST]` Back pops exactly one route, and only if the top route is still the one the back
gesture was issued for (guarded pop). A route is removed from state only **after** its exit animation
completes, so an exiting detail never degrades into an empty placeholder mid-animation.

`ENT-015` `[MUST]` Layout follows the list-detail rule (`GLB-125`):
- Single pane: the detail fills the screen; the list is not visible.
- Two-pane: the list stays visible; the detail pane shows the top route; a **close** action appears in
  the detail's app bar and clears the entire stack.

`ENT-016` `[MUST]` Route transitions:
- forward: incoming slides in from the trailing edge over the outgoing page, which shifts 12% in
  the opposite direction — about 220 ms;
- back: mirrored: the closing page slides away on top and uncovers the page beneath. Sliding pages are
  solid, with a shadow at the edge (user decision 2026-12-29);
- every page that fills the screen slides over the bottom bar, which stays in place beneath it: nothing else grows,
  shrinks or moves while a page slides, or the page would seem to move at a slant (user decision 2026-12-29);
- when the single-pane detail itself is closing, the pane transition owns the motion and the route
  adds only a small 8% slide;
- content-state change within a route (Loading to Ready/Error) is a cross-fade (180 ms in / 120 ms
  out), never a slide.

`ENT-017` `[MUST]` Loading and error states keep the app bar with a working back (and close, when
two-pane) affordance. The loading state is a skeleton (`ENT-018`), the error state is a centred
message from `GLB-034`. The strokes, lessons and examples of a word are read with it and waited for up to 60 ms, so that
the page is laid out once; what takes longer appears in its place later. An opened word page starts to slide in when
this is read, or after 100 ms at most, so that its longest frame comes before the movement and not in it.

`ENT-018` `[MUST]` The loading skeleton approximates the real header: a 126x42 dp block (headword), a
152x18 dp block (reading), a row of three equal 30 dp blocks (tabs), then three text bars at 92%, 78%
and 64% width. When pronunciation is hidden (`GLB-120`) the reading block keeps its space but is not
drawn, matching the real header.

`ENT-019` `[MUST]` Empty-detail placeholder (two-pane layout per `GLB-125`, nothing selected): centred
`titleMedium` muted text `Select an entry to see its detail`.

---

### 2. Header

`ENT-020` `[MUST]` The header, above the tab strip, contains:
1. **Headword** in `displaySmall` semibold, tone-coloured per character when tone colouring is on and
   the character count matches the syllable count. It steps down to `headlineMedium` when the headword
   exceeds 8 code points, and wraps across lines.
2. **Alternate form(s)** in `titleMedium` muted, baseline-aligned, wrapping to its own line if needed:
   the merged variant list joined by ` · ` when the entry is part of a merge group, otherwise the
   other script form when it differs, otherwise nothing.
3. A row with the **play button** (40 dp, outlined, accent), the **pronunciation** in
   `titleMedium` medium-weight accent, tone-coloured, allowed to wrap, and the **pronunciation
   toggle** button (`GLB-120`) at the trailing end. When pronunciation is hidden, the reading is not
   shown but its space is reserved (the row is measured as if it were shown) so the header does not
   reflow; the play button stays available (`MED-001`) and the headword keeps its tone colours. A
   Cantonese entry with no Jyutping shows `No Cantonese reading` here instead (`ENT-116`).
   **Alternative readings.** When the entry has alternative readings in the active romanisation —
   its `also_pr` / `taiwan_pr` notes that are full readings of the headword (`DATA-192` eligibility:
   same syllable count, fully parsed; the same readings search matches, `SRCH-078`) — a wrapping
   line directly below this row lists each one as its label from the label table (`ENT-057`) followed
   by the reading, tone marks and tone colours as for the main reading, in note order and joined by
   ` • `: `Taiwan pronunciation lè sè`. The line is in `bodyMedium` muted; the label stays visible and
   only the readings follow pronunciation visibility (`GLB-120`: not drawn, width kept). Those notes
   are not repeated in the notes row (`ENT-057`); partial alternative readings (one syllable of a
   longer word) and the Pinyin alternatives inside a Cantonese entry's Mandarin block stay notes. The
   line is part of the header's measured height, so collapse (`ENT-022`) is unaffected by visibility.
4. A wrapping row of **HSK badges** showing **every** HSK word level of the entry, one badge per
   level, each with **its own grammatical class**: `HSK n` — or `HSK 7-9` for level 7 — followed by
   ` • ` and that level's part of speech from the HSK syllabus (the parser's `part_of_speech`, e.g. 动、
   名; several rows of one level de-duplicated and joined, translated for display), e.g.
   `HSK 1 • Measure word`, `HSK 2 • Verb` for 点 (`HSK-040`…`HSK-043`). Part of speech is per level,
   never aggregated across levels; a level whose rows have no part of speech (phrases, chengyu,
   `HSK-082`) shows `HSK n` alone. The levels are the entry's direct syllabus levels (one per syllabus
   row level), its extra bracketed levels (`HSK-003`) and the levels it receives through variant
   relations (`HSK-097`, `DATA-193`); all render **identically** — a propagated badge carries the same
   pill and part of speech and has no marker distinguishing it. A single-character headword on the
   HSK recognition list shows an `HSK n · Character` badge, outlined like the word badges in its level's
   colour, before any word badges,
   even when their levels match. The recognition level is keyed by the entry's simplified form and
   remains the same across display scripts. Only word badges on the detail page show grammatical
   classes (`ENT-070`).
5. Optional inline status text (e.g. a failed word-candidate lookup message).

A loaded entry's app bar has a Share action before Close, for the entry's canonical word URL
(`GLB-110`). On Android and iOS it opens the system share sheet, with each platform's own share glyph.
On Web it is a link button that copies the URL: the icon turns into the copy check and the window's
notice says the link was copied.

`ENT-021` `[MUST]` Headword, alternate form and pronunciation are inside a text-selection container so
they can be long-pressed and copied. The play button and the pronunciation toggle are outside it so a
drag does not start a selection. A hidden reading (`GLB-120`) is not part of the selectable text.

`ENT-022` `[MUST]` The header **collapses** on upward scroll and restores on downward scroll at list
top, shared by every tab. Implementation must be placement-only (the pager keeps a constant measured
height and is translated) so collapsing does not re-measure per frame. When collapse exceeds 95%, the
app bar shows the headword as its title with a fade. Because a hidden reading keeps its reserved space
(`GLB-120`), the header height and collapse distance are the same whether readings are shown or
hidden; toggling visibility never changes the collapse fraction.

`ENT-023` `[MUST]` The collapse fraction is part of route-scoped saved state (`GLB-050`).

`ENT-024` `[SHOULD]` While optional assets are still loading, a small 58x12 dp placeholder block sits
in the badge row instead of any text. It disappears when assets resolve, whether or not any were
found.

---

### 3. Tabs

`ENT-030` `[MUST]` Tabs, in fixed order: `DICT`, `STROKES`, `SPEAK`, `WORDS`. `DICT` and `WORDS` are always
present; `STROKES` appears **only** when at least one character of the *displayed* headword has valid
stroke data with a stroke count greater than zero. `SPEAK` appears only where practice is
offered and there is a word to say (`VOICE-120`).

`ENT-031` `[MUST]` Tabs are an underline strip: full-width 2 dp `border` baseline, equal-weight
segments, uppercase letter-spaced labels, active label and its 2 dp underline in `accent`.

`ENT-032` `[MUST]` Tabs are horizontally swipeable (a pager). Tapping a tab animates to it.

`ENT-033` `[MUST]` Each tab keeps an **independent** scroll position; all positions plus the
selected tab are route-scoped saved state.

`ENT-034` `[MUST]` The selected tab is authoritative on restoration: if a restored tab is no longer
available (stroke data changed), fall back to `DICT`; a pager's own internal saved page must not
override the restored route tab.

`ENT-035` `[MUST]` Changing the tab set while the pager is alive must not crash or read a stale item
provider. Key the pager subtree on the immutable tab list.

---

### 4. DICT tab

#### 4.1 Single-entry case

`ENT-040` `[MUST]` Content order:
1. optional **redirect header** (`ENT-045`), muted, with tappable Chinese references;
2. the **numbered sense list** — one paragraph per sense, numbered from 1, bold `fg` numbers,
   `bodyLarge` body, each sense selectable and with tappable Chinese references; domain and register
   tags lead the sense (`ENT-058`). In Cantonese mode the list is split into source blocks
   (`ENT-110`);
   An entry whose only source is Unihan (or the HSK parser patch) shows its single labelled block
   (`ENT-126`);
3. **structured notes** joined by ` • `, muted, also with tappable references (`ENT-057`);
4. **Grammar** section, for a word with lessons (`ENT-127`);
5. **Examples** section (`MED-040`; Cantonese mode `MED-048`);
6. the **Parts** section (`ENT-120`), always last and not collapsible.

`ENT-041` `[MUST]` Senses are never truncated in the DICT tab.

#### 4.2 Merged group case

`ENT-042` `[MUST]` When the entry belongs to a merge group with more than one member, the DICT tab
renders one **section per member that has definitions**, each introduced by a small-caps label naming
the member's alternate-script form: `Traditional: 髮` (or `Simplified: 发` in Traditional mode).

`ENT-043` `[MUST]` Sense numbering is **continuous across sections** (member A senses 1-3, member B
senses 4-5).

`ENT-044` `[MUST]` Each member's structured notes stay with that member's section, not collected at
the bottom. Members are ordered by direct-definition count descending, original order breaking ties.
De-duplication and redirect suppression rules are `SRCH-082`. In Cantonese mode each member section
contains that member's own source blocks (`ENT-110`).

#### 4.3 Redirects and variant expansion

`ENT-045` `[MUST]` Many entries have no definition of their own and instead point at another entry.
Recognised are the variants (`variant_of`, `old_variant_of`, `erhua`, from prose
`erhua form of` / `erhua variant of` / `variant of`) and every other pointer that says the entry **is**
that word (`PIPE-027`): `see` (`深圳` → `深圳市`), `abbr. for`, `also written`, `same as`, `contracted
form of` and the like. `used in` points at a different word and is not one.

`ENT-046` `[MUST]` A redirect is resolved to a **single** target only when exactly one candidate entry
qualifies at the best matching tier. Tiers, best first:
1. traditional **and** simplified both equal the reference, and the reading matches;
2. both forms equal the reference;
3. one form matches and the reading matches;
4. one form matches.
Candidates must have non-empty definitions and must not be the source entry itself. If two candidates
tie at the best tier, the redirect stays **unresolved**.

`ENT-047` `[MUST]` When resolved, the redirect text becomes a muted header line and the **target's**
definitions become the entry's displayed senses. When unresolved, the redirect text is shown as the
entry's only content (the user still sees where to go, and the reference is tappable).

`ENT-048` `[MUST]` A structured redirect note that is consumed by the expansion is removed from the
notes row (so `variant of: 逼格[bi1 ge2]` does not appear twice).

`ENT-049` `[MUST]` A definition of the form `semantic text (variant of X[reading])` where the whole
parenthetical is the trailing content is treated as an **embedded** variant: within a merge group whose
other member is X, the parenthetical is stripped and only the semantic text is shown; standalone it is
left intact.

`ENT-050` `[MUST]` Redirect resolution must be **precomputed** in the dataset (`DATA-055`). The
reference implementation resolves redirects at read time with extra lookups per entry batch; the
successor must read a resolved `redirect_target_id` (nullable) and the target's sense ids directly.

#### 4.4 Definition prose parsing and internal links

`ENT-051` `[MUST]` Definition text contains structured markup that must be rendered as segments:
- **Structured reference**: `TRAD|SIMP[reading]`, `TRAD[reading]`, or a Latin/digit form with a
  reading, e.g. `一點|一点[yi1 dian3]`, `逼格[bi1 ge2]`, `CD[C D]`. Renders as the form for the active
  script, followed by the reading in parentheses with tone marks, and is a **tap target** covering the
  form.
- **Bare Hanzi run**: a maximal run of Hanzi (and interior middle dots) with no bracketed reading.
  Renders as-is and is a tap target.
- **Pronunciation-only bracket**: `[yi1 dian3]` with no preceding form. Rendered with tone marks
  inside square brackets and is **not** a tap target.
- **Plain text**: everything else, verbatim. Ordinary parentheses, brackets and punctuation must not
  be turned into markup.

`ENT-052` `[MUST]` A bracketed reading is only rendered as Mandarin tone marks when the dataset says
it is Mandarin. Non-Mandarin romanisations (Jyutping, Tâi-lô, POJ, Teochew, Wade-Giles) are shown
verbatim. Provenance is resolved in the pipeline (`DATA-053`), not by scanning surrounding prose at
runtime. In Cantonese mode the rules of `GLB-014` apply per source block (`ENT-110`): readings in the
Cantonese block are Jyutping; readings in the Mandarin block follow `GLB-014` items 2 and 3.

Every reading rendered inside definitions and notes — the parenthesised reading after a structured
reference, a pronunciation-only bracket, a verbatim non-Mandarin romanisation, and a note's own reading
(`ENT-057`) — follows pronunciation visibility (`GLB-120`). When hidden, the reading and its enclosing
parentheses or brackets are not drawn but keep their width, so lines wrap identically in both states.
Tap targets (`ENT-053`) are unaffected.

`ENT-053` `[MUST]` Tap targets are rendered in `accent` with an underline. A **long press** enters
text selection and must not activate the link (`GLB-056`).

`ENT-054` `[MUST]` Tapping a reference, or a run of plain Hanzi in a definition, opens the **term sheet**
of `ENT-155`, the same as a Chinese term of an English card:
1. every entry exactly matching it; for a reference ordered by the reference-ranking tiers of `ENT-046`
   (within a tier, ties are broken by the shared order of `GLB-013`, including where proper-noun
   readings fall, ending with id), the entry it resolved to first;
2. then, for each character, a group `Words at「c」` of the words starting there within the text.

The arrows step through the Chinese texts of that paragraph; the open one is highlighted. A text with one
candidate in all (one character, one reading) opens the sheet too, never its entry directly (user decision
2026-12-27): a small text is easily missed, and the arrows lead to its neighbours.
This is what makes `variant of 一點|一点[yi1 dian3]` offer both 一点 and 点.

`ENT-055` `[MUST]` A **multi-code-point** reference is one single tap range, not one per character.
Surrogate-pair characters keep their full range.

`ENT-056` `[MUST]` Selecting an entry from that sheet pushes a **nested** route, so Back returns to
the referring word with its tab and scroll intact, the sheet open again over it (`ENT-155`).

#### 4.5 Notes, labels and tags

`ENT-057` `[MUST]` Structural conventions (note kinds as spelled in `DATA-060`) are rendered from the
dataset's **label table** (`DATA-060`, built by `PIPE-079`; decided: `Q-020`). The app never derives a
label from a source key or from prose. A convention renders as its label in the active UI language
(`GLB-100`), then `: ` and its details: references (form + parenthesised reading, tap targets per
`ENT-053`), then the note's own reading, then any extra text, space-joined. Multiple notes are joined
by ` • `. Whether a convention becomes an entry note (notes row) or stays inside its sense is the
pipeline's decision (`PIPE-079`); either way the label replaces the source phrase. An `also_pr` or
`taiwan_pr` note whose reading the header shows as an alternative reading (`ENT-020` item 3, identified
by its note ordinal in the entry's alternative readings, `ENT-080`) is omitted from the notes row; every
other note of those kinds is rendered here with its label. Label copy:

| Source convention (CC-CEDICT / CC-Canto) | `en` | `zh-Hans` | `zh-Hant` |
|---|---|---|---|
| `CL:`, `M:`, `[measure word]`, `classifier for` | Classifier | 量词 | 量詞 |
| `see` | See | 见 | 見 |
| `see also` | See also | 参见 | 參見 |
| `variant of` | Variant of | 异体 | 異體 |
| `old variant of` | Old variant of | 旧异体 | 舊異體 |
| `erhua variant of` | Erhua form of | 儿化 | 兒化 |
| `contracted variant of` | Contracted form | 合文 | 合文 |
| `abbr. for`, `(abbr.)` | Abbreviation for | 简称 | 簡稱 |
| `also pr.` | Also pronounced | 又读 | 又讀 |
| `Taiwan pr.` | Taiwan pronunciation | 台湾读音 | 台灣讀音 |
| `also written` | Also written | 也作 | 也作 |
| `used in` | Used in | 用于 | 用於 |
| `surname` | Surname | 姓 | 姓 |
| `Kangxi radical N` | Radical | 部首 | 部首 |

`ENT-058` `[MUST]` **Domain, register and grammar tags.** A leading parenthesised tag on the pipeline's
allow-list (about 140 tags, `PIPE-079`; e.g. `(idiom)`, `(fig.)`, `(literary)`, `(coll.)`, `(Tw)`,
`(slang)`, `(Cantonese)`, `(TCM)`, `(pronoun)`, `(attributive)`, `(name)`, `(textiles)`,
`(Singapore)`; `(lit. and fig.)` gives two tags; an allow-listed tag after a `; ` inside a gloss
starts a sense of its own) and CC-Canto's trailing register brackets (`[colloquial]`,
`[written]`, `[written and colloquial]`) are carried as tags on the sense (`DATA-060`) and rendered
as **small tags** before the sense text: `labelSmall`, muted text inside a 1 dp `border` outline, the
label in the active UI language from the label table (e.g. `idiom` / `成语` / `成語`). Several tags keep
source order. Tags are not tap targets and are not part of the selectable sense text. Parenthesised
text that is not on the allow-list (the long tail of leading tags) and scope notes such as
`(of sb/sth)` stay **inline** as plain text, verbatim. Result cards (`ENT-070`) draw the same tags
before each numbered definition.

`ENT-059` `[MUST]` **English words in glosses.** In the DICT tab, the English words and phrases of a
sense that are English headwords (`ENT-150`; segmented as in `TXT-090`, never inside a reference, a
reading or the sense number) carry a dotted amber underline and are tap targets: a tap opens the
English Words-at sheet (`TXT-091`) at that word, the word highlighted. Opening a row of the sheet
pushes its page; Back from it shows the sheet again. Without the English pack nothing is underlined.

#### 4.6 Cantonese mode: source blocks

`ENT-110` `[MUST]` In Cantonese mode the DICT tab groups an entry's senses into **source blocks**,
labelled per block, never per sense (decided: `Q-080`, `Q-082`). Order:
1. **Cantonese block** — the CC-Canto senses for this entry's Jyutping reading, labelled
   `Cantonese (CC-Canto)` (`粤语释义（CC-Canto）` / `粵語釋義（CC-Canto）`);
2. **Mandarin block** — the carried-over CC-CEDICT senses (`PROD-045`), labelled
   `Mandarin senses (CC-CEDICT)` (`普通话释义（CC-CEDICT）` / `普通話釋義（CC-CEDICT）`), followed on the
   same row by the Mandarin entry's Pinyin (tone marks, tone-coloured, subject to `GLB-120`).

Block labels use the small-caps style of `ENT-042` and are shown whenever the entry is displayed in
Cantonese mode, even when only one block exists. Sense numbering is continuous across blocks
(`ENT-043`). Which senses go into each block is decided by the pipeline (`DATA-182`, `PIPE-052`,
`PIPE-053`); the app renders the blocks as stored.

`ENT-111` `[MUST]` When a Cantonese block exists, the Mandarin block is **collapsed** by default: only
its label row (label, Pinyin, sense count, expand chevron) is shown. Tapping the row expands or
collapses it (180 ms size animation); collapsed senses are not focusable. The expanded flag is
route-scoped saved state (`GLB-050`). When there is no Cantonese block, the Mandarin block is shown
expanded and is not collapsible.

`ENT-112` `[MUST]` For a headword with one Mandarin reading (almost all multi-character words) the
Mandarin block holds the senses of the CC-CEDICT entry joined on (traditional, normalised Pinyin), and
its label row shows that Pinyin. When several Mandarin entries are carried over (correspondence not
determinable, `PIPE-053`), the block lists them in frequency order, each introduced by its own Pinyin
as a sub-label with its senses beneath.

`ENT-113` `[MUST]` **Single-character polyphones.** The Cantonese senses are split per Jyutping
reading: each reading is its own entry (`DATA-184`) whose Cantonese block holds the CC-Canto senses for
that reading. The Mandarin senses of **all** Mandarin entries for the character are attached to the
headword as **one** Mandarin block, identical on every Cantonese entry of that character, each Mandarin
entry introduced by its Pinyin (`ENT-112`). The app never presents a Mandarin reading or sense as
belonging to a particular Jyutping reading. Example: 行 has entries `hang4`, `haang4`, `hang6`, `hong4`
and `hong2`, each with its own Cantonese block; all five show the same Mandarin block listing `xíng`,
`háng` and the other Mandarin readings.

`ENT-114` `[MUST]` CC-Canto lines marked `adapted from cc-cedict` are treated as Cantonese reading
splits: their senses form a Cantonese block labelled `Cantonese (CC-Canto, adapted from CC-CEDICT)`
(`粤语释义（CC-Canto，改编自 CC-CEDICT）` / `粵語釋義（CC-Canto，改編自 CC-CEDICT）`), placed directly after
an original `Cantonese (CC-Canto)` block when the entry has both.
- **Single-character polyphones** (`ENT-113`): adapted lines are **never** suppressed. They are the
  only per-Jyutping split of the meaning (e.g. 行 `hong4` "row; profession" vs `hang4` "to walk"),
  so every Jyutping entry keeps its adapted Cantonese block even when its text repeats the shared
  Mandarin block.
- **Monophones** (headwords with one Jyutping reading): an adapted sense whose normalised text
  duplicates a sense of the current CC-CEDICT release in the Mandarin block is suppressed by the
  pipeline (`PIPE-052`); when every adapted sense is suppressed and no original CC-Canto sense
  exists, the entry has no Cantonese block and `ENT-111`'s expanded case applies.

`ENT-115` `[SHOULD]` When the Mandarin block nearly duplicates the Cantonese block (at least 90% of
its normalised sense text already present there), the pipeline should omit the Mandarin block.
*(Decided from the source analysis — confirm with real entries.)*

`ENT-116` `[MUST]` **No Cantonese reading** (decided: `Q-115`, option (a)). A CC-CEDICT
headword with no Jyutping in any Cantonese source is shown in Cantonese mode with the muted note
`No Cantonese reading` (`无粤语读音` / `無粵語讀音`) in the header's pronunciation slot (`ENT-020`) and only the Mandarin block, expanded, with its Pinyin. No reading is ever guessed or
generated. The note is not a reading, so it stays visible when readings are hidden (`GLB-120`). Tone
colouring is off for the headword; the play button follows `MED-001` (TTS may still speak it).

#### 4.7 Unicode (Unihan) fallback block

`ENT-126` `[MUST]` **Unihan as a fallback source** (`DATA-190`, `DATA-022`). A character with no
CC-CEDICT, CC-Canto or HSK parser patch definition — including components and radicals mapped to unified
ideographs — is a **full entry** whose senses come from the Unicode `kDefinition` (`unihan` block). It
opens, renders and links exactly like any other entry, in both modes:
- **Block.** The senses form one source block labelled `Unicode (Unihan)` (`Unicode（Unihan）` in both
  Chinese UI languages; label table, `DATA-060`), in the small-caps style of `ENT-042`, shown in
  **both** modes (unlike the unlabelled Mandarin block of the Mandarin dataset). Senses are numbered
  from 1 and parsed like other senses: a `U+XXXX` mention is a tap target to that character
  (`ENT-051`, `ENT-053`).
- **Fallback only.** The block is the primary (and only) definition of such an entry; it never appears
  beside a CC-CEDICT, CC-Canto or HSK parser patch block. A character that has any dictionary entry —
  including a redirect-only variant entry — shows its dictionary content and no Unihan text. The app
  renders blocks as stored; the pipeline guarantees exclusivity (`DATA-022`).
- **Readings.** The header reading comes from `kMandarin` (Mandarin mode) or `kCantonese` (Cantonese
  mode) (`DATA-190`); a second Mandarin value or further values are alternative readings shown per
  `ENT-020` item 3. Without a reading for the active language the pronunciation slot keeps its height
  empty in Mandarin mode and shows `No Cantonese reading` in Cantonese mode (`ENT-116`). No reading is
  ever borrowed from the other language.
- **Rest of the page.** Alternate form per `ENT-020` (the `kSimplifiedVariant` / `kTraditionalVariant`
  form when one was stored); the recognition badge when the character is on the HSK list;
  the WORDS tab works as for any single character
  (`ENT-100`); the `STROKES` tab appears only when stroke data exists (`ENT-030`); the play button
  follows `MED-001`/`MED-011` (TTS only; no recording exists); the Parts section applies
  (`ENT-120`).

The **HSK parser patch** block (`DATA-022`, `PIPE-044`) is presented the same way: an HSK word
CC-CEDICT lacks (e.g. 精彩纷呈) gets its definition from the pinned HSK parser's `cedict_patch.u8`
(CC BY-SA 4.0), merged into both datasets as a labelled source; it is one block labelled
`HSK parser patch`, shown in both modes, never beside another block.

#### 4.8 Parts (decomposition)

Each Hanzi of the displayed headword can be broken down into its components, and the characters it
is itself a component of can be listed. This is **not** the deferred Character origins feature
(`MED-050`…`MED-058`): decomposition ships in v1 from the `decomposition` pack (`DATA-191`, built by
`PIPE-081` from BabelStone IDS), and no rule here depends on origin data. It is separate from the
inside-words button (`ENT-073`), which lists dictionary *words* inside a word.

`ENT-120` `[MUST]` **Section.** A section labelled `PARTS` (`部件`; the `SectionLabel` style of the
other DICT sections) is the **last** section of the DICT tab (`ENT-040`), after Examples, in both modes
and for single- and multi-character headwords alike. It is not collapsible.
- It lists the **distinct Hanzi** of the displayed headword (active script), in headword order, each
  once; Latin letters, digits and punctuation are skipped. A headword with no Hanzi has no section.
- Per character, one **block**: its heading (`ENT-121`), `Made of` (`ENT-122`) and `Appears in`
  (`ENT-123`). Consecutive blocks are separated by a full-width hairline in `border`, edge to edge of
  the pane, with equal space above and below it.
- Decomposition data is read **after the rest of the entry** has rendered and only once the section
  comes into view (`ARCH-133`), never as part of the entry read (`ENT-080`, `ENT-081`): senses and
  Examples never wait for it, and the section shows its own loading state in place (`ENT-125`).
- Expanded parts are route-scoped state.

`ENT-121` `[MUST]` **Character heading.** Each stacked card begins with a 48 dp glyph
target with rounded hover and focus feedback. A unique entry opens directly. Several exact
entries open the candidate sheet, even when their pronunciations coincide. Show distinct
dictionary readings for the active mode, the occurrence stroke count, the indexing radical and
the Unihan kDefinition if present. Word senses remain unchanged.

The root picker starts in the displayed script. List aligned forms from this word (including merged
entries) first, then other Unihan simplified and traditional forms. Only include successfully loaded
drawings. Hide the picker with fewer than two choices or while inside a component. Use a thin
outline and the panel colour for the menu. The choice is local to the character and shared by
DICT and STROKES. It leaves the entry and global script preference unchanged.

`ENT-122` `[MUST]` **Made of.** Tap a stroke or the equivalent component tile to zoom into the
original drawing, fading the siblings and transitioning the colours. Each tile shows the glyph,
position, original stroke ranges and an optional short Unicode meaning. Mark the indexing radical
with plain text. Use two columns on phones and up to three on wider cards. Repeated components
have independent occurrence IDs. Back returns one level, and a leaf offers a return to the full
character. Keep the text tree as a fallback when the root lacks a drawable split.

`ENT-123` `[MUST]` **Appears in.** The characters built directly from this one, with their count, as
tiles (glyph, reading, first sense; tiles share a row's height, two columns on a phone, more as the
pane widens); a tile with an entry opens it, one without is inert and muted. Paged (`Show N more`); a
character used nowhere says `Not a part of any other character`.

`ENT-124` `[MUST]` **Chip row.** With two or more of these targets — `字 · Made of` for a character
with components, `字 · Appears in N` for one used elsewhere (`Made of` / `Appears in N` for a
single-character headword), empty ones skipped — a chip row (the HSK selector's translucent bar and
chips, `TranslucentChipBar`) starts the section, between its label and the first block; with fewer
there is no row. The DICT tab has **no** chip row at its top. The row scrolls in with the page; once it
reaches the top of the list viewport it **sticks** there, translucent with content scrolling beneath
and no shadow, for as long as the user is within the section (it is the end of the list). The
chip of the block under the row is selected and kept in view; tapping a chip scrolls its target (the
character's heading, or its `Appears in`) to just under the stuck row.

`ENT-125` `[MUST]` **States, offline and absence.** While data loads, each section shows skeleton
cards in place. Failures and an absent `decomposition` pack (Web before the first fetch completes or
after a failed one, `MED-084`) follow `GLB-035`: the section says `Not available` and the rest of the
entry is unaffected (`ENT-108`). On Web the pack is fetched the first time the section loads, then
stored persistently and versioned with the dataset (`MED-084`, `ARCH-145`). The sequence used follows
the script and mode (G for Simplified, T for Traditional in Mandarin mode, H in Cantonese mode, each
falling back to the default sequence, `DATA-191`), so changing script refreshes the section
(`ENT-092`). A route saved on the former `PARTS` tab restores to `DICT` (`ENT-034`).

`ENT-128` The DICT drawing uses the stroke library’s explicit membership for each stroke. The parts of a
character are its direct children (㐡 = 九 + 耎). A child that has no character of its own opens into
its smallest parts (売 = 士 + 冖 + 儿), and a radical is never split between children. To reuse
a standalone child split, check that each child’s strokes can be matched by normalized position
within that occurrence. Stop drilling when evidence is insufficient. A stroke permutation inside
one child preserves its membership. Keep the original numbering throughout.

#### 4.9 Grammar

`ENT-127` `[MUST]` **Grammar section** (decided 2026-12-23). In both modes an entry whose word is taught by
grammar lessons (`packs/grammar.db`, `word_lesson`) shows a **Grammar** section in the DICT tab directly
below its definitions and notes, above Examples: a `SectionLabel` with the count and one row per lesson
(title, HSK levels as `HSK 3–5` in the first level's colour, chevron). Rows are ordered by first HSK level,
lessons without a level last (user decision 2026-12-23). Three rows show, the rest behind
`{0} more lessons`; a single extra row is shown instead of the button. A row pushes the lesson
(`ENT-160`). An entry without lessons shows nothing, and never reads the pack: the dataset flags the
words that have some (`DATA-219`).

`ENT-160` `[MUST]` **Lesson screen.** A lesson is a detail route like an entry (`GLB-125`): it opens in the
side pane or over the list, is pushed over the page it was opened from, and has back, share
(`GLB-117`) and the title in the bar once the page's own title has scrolled away. The bar is translucent, without a
shadow, and the lesson scrolls beneath it to the top edge (`GLB-074`; user decision 2026-12-27). It keeps
the mode it was opened in: the lesson teaches Mandarin in both, so its sentences, pinyin and voice are
Mandarin, while the script, the entries behind its words and the word sheet are those of the mode
(user decision 2026-12-23). Example sentences have tone colours only in Mandarin mode, where they match the pinyin.

`ENT-161` `[MUST]` **Lesson content**, in one scroll: title (28 sp) and HSK badges; **Patterns** on the
level's tint (three, then `{0} more patterns`); **Explanation** (headings, paragraphs, patterns, examples,
lists, tables that scroll sideways when wider than the page); **Examples**; **HSK points this lesson
teaches** (two, then `{0} more points`; a tap shows the point in the HSK list, `HSK-102`); **Related
lessons**; **Source**, with the licence of that lesson.
- **A Chinese word in the text** opens the term sheet (user decision 2026-12-24), as a Chinese term of a
  definition does (`ENT-054`, `ENT-155`): the word's own entry first (`DATA-219`), then the words at each of
  its characters. The arrows step through the Chinese words of that paragraph; the open one is highlighted.
  A word with one candidate in all (我) opens the sheet too (user decision 2026-12-27, `ENT-054`).
- **An example sentence** works like one on a word's page (user decision 2026-12-24): a tap opens the
  word-candidate sheet at that place in the sentence, longest words first (`MED-043`, `MED-044`).
- Text can be selected (`GLB-056`).
- An example shows the sentence in the active script, its pinyin and its translation, with a play
  button. An incorrect example is marked `✕ Incorrect`, struck through and has no play button.
- The explanations are in English in every interface language.

---

### 5. WORDS tab

`ENT-060` `[MUST]` Sections, in order, each with a small-caps label and count, omitted when empty:
1. `Within 「word」` — dictionary words contained inside this word (sub-spans), longest-first;
   parent-reading promotion applies (`SRCH-104`).
2. `Starting with 「word」` — longer headwords beginning with it.
3. `Containing 「word」` — headwords containing it at position 1 or later.
4. `Containing reversed` — headwords containing the reversed headword (e.g. from 上海 find 海上).
   Omitted when the reversed string equals the original.

`ENT-061` `[MUST]` All rows are compact cards (`SRCH-097`) with the same content rules as search
result cards, including merge variants, clamped definitions and pronunciation visibility (`GLB-120`:
a hidden reading keeps its space, the play button stays). Rows of the `Starting with`, `Containing`
and `Containing reversed` sections whose headword has two or more Hanzi carry the inside-words button
(`ENT-073`); `Within` rows carry none, since the section already lists every word inside the entry
(as inside-words rows, `SRCH-105`).

`ENT-062` `[MUST]` `Within` rows are keyed by (start, length, entry id) and de-duplicated by entry id
after merge grouping, so one entry never appears twice in that section.

`ENT-063` `[MUST]` When every section is empty, the tab shows `No related words.`

`ENT-064` `[SHOULD]` Related-word sections are **paged**, not fully hydrated. The reference
implementation eagerly fetched up to 500 entries per section (up to about 1500 hydrated entries per
entry opened, each with JSON parsing) — a primary cause of slow entry opening. The successor must
fetch a first page (25 per section is recommended) and load more on scroll.

`ENT-065` `[MUST]` Each row's play button reflects the **actual** availability of pronunciation audio
for that entry (recording or TTS, `MED-001`). The reference implementation hard-coded the WORDS-tab
buttons to enabled.

`ENT-066` `[MUST]` With two or more sections, a sticky row of navigation chips (the HSK level chips'
component, `HSK-012`) tops the tab: one chip per section, labelled like the section with its count,
horizontally scrollable at narrow widths. Tapping a chip scrolls the list to that section's label;
the chip of the section under the row is selected and kept in view as the list scrolls. Rows inside
each section follow the ranked order (`SRCH-070`).

---

### 6. STROKES tab

`ENT-066` `[MUST]` One practice pane per distinct character of the displayed headword that has valid
stroke data, laid out 1 / 2 / 3 per row at compact / medium / expanded widths. Behaviour: `MED-060`.

---

### 7. Shared card component

`ENT-070` `[MUST]` One card component serves search results, sub-span rows, sheet rows, HSK cards and
WORDS rows. Its inputs: the entry, the merge-group member entries, script mode, the merged variant
list, selected flag, tone-colour flag, pronunciation-visible flag (`GLB-120`), compact flag,
container colour override, audio availability (tri-state: unknown / unavailable /
available), playing flag, the HSK word levels to badge (direct, extra and via variants, `ENT-020` item 4),
the source block whose definition is shown (for the `Unicode (Unihan)` / `HSK parser patch` provenance tag,
`ENT-126`, `SRCH-079`), the matched alternative reading when the card was reached through one
(`SRCH-078`), the inside-words input (`ENT-073`), and callbacks for tap and play.

On every card surface — search results, the HSK grid, related and sub-span rows, sheet rows, Word of
the Day — the HSK input renders **only level badges** (`HSK n` / `HSK 7-9`, `HSK-040`); the card never
shows a part-of-speech (grammatical class) tag, which belongs to the entry header alone (`ENT-020`
item 4, `HSK-041`). A single-character entry's outlined recognition badge appears before the word
badges. Cards in the HSK page's Characters list show the recognition badge alone.

Where the card has the tick and the star (`KNOW-002`, `LIST-002`), they stand in its lower right corner: in the row of the HSK badge, or, on a
card without one, beside the last line of the meaning if that line leaves them room, 4 dp under a longer line above it (user wish 2027-01-02). Otherwise they get a row of their own.

`ENT-071` `[MUST]` Its content derivation (definition concatenation, redirect header suppression,
embedded-variant stripping, note visibility) is the merge logic of `SRCH-082` and must be implemented
once and shared. Every card is backed by a dictionary entry — HSK cards included, since every HSK
word links to an entry (`HSK-050`, `HSK-056`) — so there is no disabled or entry-less card variant.

`ENT-073` `[MUST]` **Inside-words button** (`SRCH-105`, which defines its contents, look and
behaviour). The button and its expander are **part of the shared card component**, implemented once,
so they look and behave the same on every surface. Every card whose headword has **two or more
Hanzi** (`GLB-001`) carries it, whatever the surface: search results of every query kind, compact and
related rows (WORDS tab, `ENT-061`), HSK cards (`HSK-022`) and word-candidate sheet rows (`TXT-040`),
the latter two where their layout allows as those surfaces specify. Exceptions: rows *inside* an
inside-words expander and `Within` rows (`ENT-061`) have none, a combination card (`SRCH-065`) has
none, and the button is omitted when the entry's `within` list is empty. Inputs: the entry's `within`
count (read with the card's batched hydration, `DATA-100`…`DATA-102`), the expanded flag (owned by the
surface: per (word, row count) while its list lives) and a toggle callback; row entries are hydrated
only when the expander opens. Tapping the button never opens the card's entry; tapping a row opens
that row's entry (`SRCH-131`; on the entry page as a nested route, `ENT-056`).

### 7a. English lookup (ECDICT)

`ENT-150` `[MUST]` **English headwords.** With `packs/english.db` (SCHEMA, binding) the app looks up
English headwords exactly — after the key rules (NFKC, lower case, `’` → `'`, hyphens between
letters → space, whitespace collapsed) — in Search (`SRCH-024`), passages (`TXT-090`) and Chinese
glosses (`ENT-059`). There is no fuzzy or prefix English lookup. Without the pack every English
feature is absent and nothing else changes. On Web the pack is fetched in the background on first
need; the current search runs again when it arrives.

`ENT-151` `[MUST]` **English card.** One card design with the Chinese card (`ENT-070`): the headword
(bold, Latin), the IPA `/…/` in `accent` where the reading goes, the play button (`MED-090`), the
redirect line (`ENT-152`) and the numbered definitions; a phrase of
several words has `+ N more words within`: its words' **full** cards as rows (play button, every
definition, tappable terms). Each definition line
starts with its **marker** drawn as the small outlined tag of `ENT-058` — part of speech (`n.` → Noun,
`vt.`/`vi.`/`v.` → Verb, `a.`/`adj.` → Adjective, `adv.`, `prep.`, `conj.`, `pron.`, `int.`…) or field
(`[医]` → Medicine, `[计]` → Computing, `[化]` → Chemistry, `[网络]` → Internet…), localised — then its
Chinese **terms**, each its own tap target, larger than body text (21 sp on cards, 23 sp on the page)
with a dotted underline. The source writes them in Simplified; while the mode's script setting is Traditional they are
converted (OpenCC, as Reading does; Hong Kong characters in Cantonese mode), also in the hover preview, the term sheet's
title and the shared text. Terms look like any passage: tone colours (`GLB-066`) and, while pronunciation is
shown (`GLB-120`), the reading above each character (Pinyin, Jyutping in Cantonese mode), from the same analysis as
passages (`TXT-010`); hiding it only closes the lines up. `、` separates terms and `；` groups. A trailing `（…）` note stays plain
text. The header opens the English page: its tap area runs from edge to edge of the card and from the
card's top (following the rounded corners) to the end of the IPA, the play button keeping its own. Its ripple is the ordinary one, spreading
from the finger, masked by a vertical gradient: the further from the card's top, the less visible, and gone
over the first definition line, with no hard edge. Without an IPA the headword is
centred vertically on the play button. A term
opens its term sheet (`ENT-155`). The card as a whole is not one button.

`ENT-152` `[MUST]` **Forms.** A query that is an inflected form shows:
- when the form is a headword with definitions of its own (`banked`): its own card, then its lemma's
  card with the line `Its past tense and past participle: banked`;
- otherwise (`apples`): the lemma's card alone, with `Its plural: apples`.
The form in the line is a link to its page.

`ENT-153` `[MUST]` **Frequency badge only**, and on the English page only (`ENT-154`), never on a card,
which must stay short. Band 1/2/3 → `Top 1k` / `Top 5k` / `Top 20k`. No exam,
Collins or Oxford badges.

`ENT-154` `[MUST]` **English page** (route `/en/word/<headword>`, `GLB-110`; the same in both modes):
one page, no tabs — headword, IPA, play, badge, redirect line, the definitions (`ENT-151`, terms at
23 sp), `Forms` (each form a link), `Also` (the other cards of the same lookup), `Words within` (a
phrase's words), `Appears in phrases` (the headwords of several words that hold this one as whole words, most
useful first, 25 at a time; `hospital` → `general hospital`) and `In Chinese definitions` (the Chinese entries whose glosses use the word — the
English side of Search for it, by source; `No Chinese definitions use “…”.` when none). With two or more sections their chips form the sticky row of the entry page's WORDS tab and
Parts section (`ENT-066`): the section under the row is selected, a tap scrolls to it. In two-pane
layouts it opens in the side pane like an entry.

`ENT-155` `[MUST]` **Term sheet** `Words at「迷」`. Tapping a Chinese term runs the ordinary Chinese
lookup on its text — no pre-linked entry, no guessed reading: first every entry spelled exactly like the
term (all readings: 行 háng / xíng / héng), then for each character a group `Words at「c」` of the words
starting there within the term. Without an entry for the whole term it says `No entry for「…」` and
shows the groups. The arrows step through all terms of that headword in order (风扇 → 迷 → 狂热者 → …
for `fan`); the term is highlighted in its card while the sheet is open. Opening a row pushes its page;
Back returns to the sheet. A term sheet opened from an English sheet has a back arrow to it.

---

### 8. Data required per entry

`ENT-080` `[MUST]` To render an entry page the app needs, in **one** read:
entry id; traditional and simplified forms; display reading and canonical numbered reading; syllable
and tone arrays; ordered senses with their tags (`ENT-058`) and, in Cantonese mode, their source
blocks with each Mandarin block's Pinyin (`ENT-110`…`ENT-116`); structured notes with labels from
the label table (`ENT-057`); resolved
redirect (kind, header text, target id, target senses); frequency rank; HSK levels with per-level part
of speech, including extra levels and levels via variants (`DATA-193`); the entry's alternative
readings for the header (`ENT-020` item 3: kind, note ordinal, display reading and tones of each
eligible `also_pr` / `taiwan_pr` reading, `DATA-192`); the source-block kinds including `unihan` and
`hsk_patch` (`ENT-126`); merge-group id and member ids; and the *first page* of each related-word
section. Decomposition is **not** part of this read (`ENT-120`).

`ENT-081` `[MUST]` The reference `EntryDetailData` also carried a per-character entry list
(`chars`) that no UI ever rendered. It cost one exact lookup, one merge grouping and one hydration per
character of every opened headword. It must not exist in the successor. The Parts section
(`ENT-120`…`ENT-125`) does not revive it: its parts are looked up after the entry has rendered.

`ENT-082` `[MUST]` Related-word sections and sub-spans are answered by indexed lookup (`DATA-100`),
never by per-character posting-list intersections at runtime. `Within` is precomputed for entries of
up to 8 code points and computed on demand for longer headwords (`DATA-101`, `DATA-102`).

---

### 9. Interaction, scrolling and lifecycle

`ENT-090` `[MUST]` Vertical scroll drives header collapse; horizontal drag belongs to the pager. The
collapse handler must ignore horizontal deltas.

`ENT-091` `[MUST]` Content scrolls beneath the transparent system navigation bar; each tab page pads
its own bottom inset (`GLB-072`).

`ENT-092` `[MUST]` Changing script mode re-fetches **every** route in the stack (they may render
different headwords, merge groups and related words) and keeps the stack shape and route keys. While
refetching, each route keeps showing its previous content and is refreshed in place when its new data
arrives (`GLB-030`, progress per `GLB-033`); only a route that had no content yet shows its skeleton. A
failure marks the affected routes with the error state.

`ENT-093` `[MUST]` A real change of the user's dictionary mode (`PROD-043`) **clears** the stack
(entry ids are dataset-scoped — `GLB-044`). Opening a link whose mode differs from the user's
(App Links / Universal Links, Web URLs, the widget — `GLB-110`) is **not** a mode change: the
persisted mode is untouched, the link's entry route records the link's mode (`ENT-010`) and routes
pushed from it carry the same mode, and once the stack is left (popped past its root or closed) the
app is back in the user's own mode. Each route's Web URL uses its own route's mode segment.

`ENT-094` `[MUST]` Any pending word-candidate lookup is cancelled and cleared when: the detail is
closed, a route is popped, the script changes, the dataset changes, or the destination changes.

`ENT-095` `[MUST]` Rapid taps on definition references keep only the latest lookup.

---

### 10. Edge cases (all `[MUST]`)

`ENT-100` A single-character entry has no `Within` section.

`ENT-101` An entry whose reversed form equals itself (single character, palindrome) has no
`Containing reversed` section.

`ENT-102` An entry with no definitions, no notes and an unresolved redirect still renders header,
tabs, and the WORDS tab.

`ENT-103` An entry id that no longer exists in the current dataset produces the error state, never a
crash.

`ENT-104` A 19-character idiom headword must wrap and remain fully visible with no clipping at the
largest supported font scale.

`ENT-105` Headwords containing digits or Latin (`110`, `2019冠状病毒病`, `K金`) render normally;
tone colouring is skipped because the counts do not match (`GLB-066`).

`ENT-106` A reference in a definition pointing at a form with several readings opens the sheet with
all of them, the best-tier one marked default — it must not silently pick one.

`ENT-107` Opening a nested route for a word already deeper in the stack is allowed (cycles are
permitted); each visit has its own route key and scroll state.

`ENT-108` If asset loading throws, the entry keeps its dictionary content and simply has no examples,
strokes or recorded audio (`GLB-035`).

## Pronunciation, Audio, Sentences and Strokes

Asset families beyond the core dictionary: recorded audio, example sentences, stroke data and the
decomposition data (the `decomposition` pack, `DATA-191`, rendered by `ENT-120`…). Delivery is `MED-084`: on mobile they are installed with the app;
on Web they are fetched when needed and, except the decomposition data, are not part of the offline
set.
Any family can still be absent or incomplete, so all are subject to `GLB-035` (graceful absence).
Character origins are deferred (see the Deferred list at the end of this part).

---

### 1. Recorded pronunciation audio

`MED-001` `[MUST]` A pronunciation **play button** appears on every entry card and in the entry-detail
header. It is enabled when a recording plan exists for that entry **or** TTS can speak it
(`MED-011`), and disabled only when neither is available. It shows a breathing pulse on the speaker
glyph while its own audio plays, and is otherwise a static outlined accent button. Pronunciation
visibility (`GLB-120`) never affects it.

`MED-002` `[MUST]` Only one playback is active at a time. Starting a new one cancels the previous one
and clears its playing state. Playback state is a single "currently playing entry id" so exactly one
button animates. A Voice recording session (`VOICE-063`)
owns the audio session: starting it stops any playback or TTS, and play controls are disabled while
it records, so playback cannot start during recording.

`MED-003` `[MUST]` An **audio plan** is an ordered list of asset paths plus a `gaps` flag. Playing a
plan plays its clips in sequence.

`MED-004` `[MUST]` Audio is addressed by **canonical numbered pronunciation**, never by characters, so
homophones share one verified recording and so entries with two readings (便宜 `pian2 yi5` vs
`bian4 yi2`) cannot pick the wrong clip.

`MED-005` `[MUST]` The canonical key is built by lowercasing each syllable, folding `u:` and `ü` to
`v`, requiring every syllable to carry an explicit tone digit, and joining with `_`
(`za2 zhi4` becomes `za2_zhi4`). A reading with any untoned syllable has no word key.

`MED-006` `[MUST]` Plan selection:
- **Multi-character entries** prefer a matching full-word recording; otherwise they fall back to the
  per-syllable sequence.
- **Single-character entries** prefer a complete per-syllable plan; a full-word recording is used only
  when the required syllable recording is missing.

`MED-007` `[MUST]` Per-syllable resolution folds `u:`/`ü` to `v`, requires an explicit tone digit, and
allows one fallback: a neutral-tone syllable (`5`) may use the tone-1 recording. Any unresolved
syllable sets `gaps = true` while the resolvable clips are still played.

`MED-008` `[MUST]` Availability for a list of visible cards is computed in one batched off-thread pass
per result set, not per card render, and is invalidated when the result set, query, script, mode or
dataset changes.

`MED-009` `[MUST]` Playback errors are silent — the button simply stops animating. No error text.

`MED-010` `[MUST]` Recorded audio (word and syllable clips; sizes in `DATA-170` and `PERF-070`) is
delivered per `MED-084`: installed with the app on mobile, so every recording is playable offline from
first launch. On Web clips are fetched when needed and are not available offline; until a needed clip
has been fetched, the play button uses TTS (`MED-011`).

`MED-011` `[MUST]` When no recording exists for an entry (always the case for Cantonese entries,
`DATA-186`), or on Web while its clip is not yet fetched or the fetch failed, the play button speaks
the headword in the active script via platform TTS (language per `MED-022`) instead of being disabled.
There is **no visual distinction** between recorded and TTS playback: same button, same pulse
(`MED-001`), same single-playback rule (`MED-002`). On Web, a tap that falls back to TTS also starts
fetching the clip so later taps play the recording. *(Decided: `Q-060`.)*

`MED-012` `[MUST]` Ambiguous legacy recordings (a clip that cannot be attributed to exactly one
reading) must be excluded from the catalogue rather than guessed.

---

`MED-090` `[MUST]` **English pronunciation.** The play button of an English headword plays, on Web,
`data/packs/audio-en/<slug[:2]>/<slug>.ogg` (slug rule in SCHEMA `packs/english.db`), and on a load
error or 404 speaks the word with the browser's `en-US` voice. Android and iOS speak it with the
platform's English voice and hide the button when there is none (no fallback to a Chinese voice).
Tapping again stops.

### 2. Text-to-speech (sentences)

`MED-020` `[MUST]` A **sentence action row** appears under every passage: play/stop (TTS), translate,
copy. Buttons are 40 dp outlined accent icon buttons; disabled when the text is blank. Where the
surface offers script conversion — the Reading passage (`TXT-081`…`TXT-084`), the OCR text view's
`All text` card (`CAM-130`…`CAM-135`) and the Voice transcript header (`VOICE-096`) — the conversion
**split button** (`TXT-081`) sits to the right of that surface's actions; conversion is a view state
(`GLB-009`). Play, translate and copy always act on the **displayed** text: the converted text while a
conversion is shown, the original otherwise.

`MED-021` `[MUST]` The play button becomes a stop button while that exact text is speaking, with a
cross-fade+scale icon transition. Tapping stop cancels; tapping play on a different text switches.

`MED-022` `[MUST]` TTS language follows the script/mode: Simplified Mandarin uses `zh-CN`, Traditional
Mandarin `zh-TW`, Cantonese `yue-HK` (falling back to `zh-HK`). The voice is that of `MED-111`.

`MED-023` `[MUST]` TTS availability varies by device. Initialisation failure, a missing voice, or a
speak error must leave the UI consistent (button back to play) with no error dialog.

`MED-024` `[MUST]` TTS is stopped and released when the owning state holder is destroyed and when the
dataset is replaced.

`MED-025` `[MUST]` Sentence action rows appear on: the Search sentence card, the Reading passage
(including text shared into the app from another app on Android, `TXT-080`), the
Camera `All text` card, each Camera line card, and each Voice transcript line (`VOICE-040`). Play/stop on a transcript line follows the
recording rule of `MED-002` (unavailable while recording). The conversion split button (`MED-020`)
appears once per surface — on the Reading passage row, the `All text` card (it converts every line
card too, `CAM-135`) and the Voice header (the whole transcript, `VOICE-096`) — never on the Search
sentence card, individual Camera line cards or individual transcript lines.

---

### 3. Translate hand-off

`MED-030` `[MUST]` The translate action hands the text to an **external** translator; the app never
translates sentences itself and itself makes no network request (`PROD-070`). The translate action is
available on every platform (decided: `Q-061`): the Google Translate app on Android (`MED-031`),
Apple Translation on iOS (`MED-032`), Google Translate in a new tab on Web (`MED-033`). Where a
platform target cannot take the text, the shared fallback is the **Google Translate web URL**:
`https://translate.google.com/?sl={source}&tl=en&text={URL-encoded text}&op=translate`, where
`{source}` is `zh-CN` for Simplified Mandarin, `zh-TW` for Traditional Mandarin and `yue` in
Cantonese mode. The text appears only in this outbound URL, never in the app's own routes
(`GLB-110`).

**Length cap (decided: `Q-118`).** The text is trimmed and capped at **1,500 code points** on every
platform. The cap exists because Google Translate limits how much text a URL (and its input box)
accepts; URL-encoding Chinese triples its byte length, so longer text would be truncated or rejected
by the server. Longer text is cut at the last sentence boundary (`。！？!?` or a line break) before the
cap — or at the cap itself when there is none — and a brief note `Only the first part was sent to
translate.` is shown.

`MED-031` `[MUST]` **Android:** send `ACTION_PROCESS_TEXT` with `EXTRA_PROCESS_TEXT` (and
`EXTRA_PROCESS_TEXT_READONLY = true`) targeted at the package `com.google.android.apps.translate`,
declared in the manifest's `<queries>` block so it is visible. No activity class names are hard-coded.
If Google Translate is not installed or the intent does not resolve, open the web URL of `MED-030` in
the default browser (`ACTION_VIEW`). If that fails too, show a brief toast
`No app available to translate`.

`MED-032` `[MUST]` **iOS:** present the system translation sheet of Apple's Translation framework
(`.translationPresentation`) with the text. The framework (iOS 17.4+) is always present because the
iOS minimum is 26 (decided: `Q-116`). The sheet is used whenever `LanguageAvailability` reports the
source language (`zh-Hans`, `zh-Hant` or, in Cantonese mode, `yue-Hant`) → `en` as supported; only
when the pair is unsupported is the web URL of `MED-030` opened instead (system browser).

`MED-033` `[MUST]` **Web:** open the web URL of `MED-030` in a **new tab** (`noopener`), directly
from the click handler so popup blockers allow it.

*Post-v1 note:* letting the user pick another translator (a generic chooser or a translator setting)
is out of scope for v1; the Google Translate target is hard-coded.

---

### 4. Copy

`MED-035` `[MUST]` The copy action places the trimmed text on the clipboard as plain text. No
confirmation is required on platforms that show their own.

---

### 5. Example sentences

`MED-040` `[MUST]` The entry-detail DICT tab shows an `Examples` section with a count when example
sentences exist for the entry's **simplified** headword (Mandarin mode; Cantonese mode: `MED-048`).

`MED-041` `[MUST]` Each example shows the Chinese sentence (in the active script) at 20 sp with 33 sp
line height, then its English translation in muted body text.

`MED-042` `[MUST]` Occurrences of the headword inside the sentence are highlighted with the
`highlight` background (every occurrence, not just the first).

`MED-043` `[MUST]` Every Hanzi in the sentence is an individual tap target that opens the
word-candidate sheet for that offset within the sentence. The sheet's previous/next controls move to
the nearest character in the sentence that is covered by a dictionary word, skipping characters that
are not, and are disabled when there is none in that direction (`GLB-058`). Tap ranges must be per
code point with correct offsets, including for supplementary characters.

`MED-044` `[MUST]` Long-press selects text without following the tap (`GLB-056`).

`MED-045` `[MUST]` Five examples are shown initially, with an expander `+ N more examples`; once
expanded a `- Show fewer` toggle returns to five. The expanded flag is remembered per (headword,
example count) while the route lives.

`MED-046` `[MUST]` Examples are looked up by exact simplified headword and capped (20) at the data
layer.

`MED-047` `[MUST]` Examples are **ranked in the pipeline**, not by source order: sentences in which
the headword is a standalone word of the segmented sentence come first, then the others; within each
group shorter sentences come first, sentence id breaking ties. The cap of `MED-046` keeps the top 20.
The app renders the stored order. *(Decided: `Q-062`.)*

`MED-048` `[MUST]` **Cantonese example sentences.** In Cantonese mode the `Examples` section shows
Cantonese sentences from Tatoeba `yue` (`DATA-188`, sources `PIPE-077`) instead of the Mandarin pairs:
- only the short subset is used (sentences of at most 20 characters); long paragraph-like sentences
  are omitted;
- each sentence is shown with its English translation, taken from Tatoeba's translation links and
  English sentences (pinned like the other sources); a sentence with no linked English translation is
  not included;
- sentences are looked up by exact **traditional** headword, ranked per `MED-047` using Cantonese
  segmentation, and capped at 20;
- the text is Traditional in the source and is converted to Simplified at build time for the
  Simplified script (as `PIPE-017`);
- `MED-041`…`MED-045` apply unchanged; taps open the Cantonese word-candidate sheet.

Attribution (CC BY 2.0 FR) is listed in `SET-040`.

---

### 6. Character origins

Deferred to post-v1 (`MED-050`…`MED-058`, see Deferred below). No v1 rule depends on origin data.
Character **decomposition** (IDS structure and components) is not part of origins: it ships in v1 as
the DICT tab's Parts section (`ENT-120`…`ENT-125`, `DATA-191`).

---

### 7. Stroke order and practice

`MED-060` `[MUST]` The `STROKES` tab shows one practice pane per distinct character of the displayed
headword with valid stroke data (1/2/3 columns by width). The practice canvas is capped so a whole
card fits on short screens (window height minus 260 dp, clamped to 180-420 dp).

`MED-061` `[MUST]` Stroke data per character: an ordered list of stroke outlines (filled paths), an
ordered list of **medians** (polylines through each stroke's centre), and an optional radical stroke
index list. Coordinates arrive in a y-up 1024-unit space with a standard offset; rendering normalises
them into a centred y-down viewport via `y' = 900 - y`. Outlines, medians, touch input, hints and
completed strokes must all share that one transform.

`MED-062` `[MUST]` Two modes per card: **Animation** and **Practice**. Every card starts animating as
soon as the tab is shown, all at once; there is no static preview mode. Animation shows **Replay** and,
when the character supports practice (`MED-070`), a labelled **Practice** button; Practice shows hint,
reset, outline and a **Watch** button that returns to the animation and replays it. The header shows the glyph
and stroke count followed by the same root form picker as DICT (`ENT-121`). Changing characters
restarts playback or the current quiz with the selected drawing.

`MED-063` `[MUST]` Animation reveals each stroke's real filled outline progressively by masking it with
its median, in stroke order, with a configurable inter-stroke delay (default 120 ms) and a per-stroke
duration derived from the median's length. Replay restarts from the first stroke, also while an
animation is still playing. Both modes use monochrome ink throughout, including the
radical, trace and hint. Speed follows `SET-024`. Only the DICT decomposition view assigns
component colours from the Ink & brick palette, with distinct colours for repeated occurrences.

`MED-064` `[MUST]` Practice is a **touch-first guided quiz**: the user traces the expected stroke; the
attempt is accepted or rejected; accepted strokes stay drawn; the expected index advances; completing
the last stroke completes the character with a brief pulse.

`MED-065` `[MUST]` Stroke acceptance criteria (all must hold, with a leniency multiplier):
- start point within tolerance of the median's start (default 250 units);
- end point within tolerance of the median's end (default 250);
- average sampled distance to the median within tolerance (default 350, halved when the outline is
  visible);
- maximum sampled distance within tolerance (default 260);
- coverage: at least 60% of the median's resampled points have an input point within 150 units;
- length ratio between 0.35 and 2.35 of the median length (padded to be forgiving on very short
  strokes);
- direction similarity positive (a reversed trace is rejected);
- normalised shape distance within 0.40;
- the trace must not match a **later** stroke more closely (with an 8-unit advantage margin for the
  expected stroke).
Both forward and backward traces are evaluated so a stroke drawn the wrong way is explicitly rejected
rather than silently matched.

`MED-066` `[MUST]` Sampling uses 30 resampled points (minimum 8); adjacent duplicate input points are
removed first.

`MED-067` `[MUST]` A rejected attempt increments the mistake counters, briefly flashes the failed
trace (about 220 ms), and after **2** mistakes on the current stroke shows an animated hint tracing the
expected median (about 520 ms). Mistake count and hint reset when the stroke is accepted.

`MED-068` `[MUST]` A reset action clears accepted strokes and mistakes and returns to the start of
practice. Outline visibility is independently toggleable per character.

`MED-069` `[MUST]` Intentional boundaries: one difficulty level, no saved history, no scores, no
component shortcuts. Stroke recognition operates independently of decomposition.

`MED-070` `[MUST]` Malformed medians must not drop the stroke outlines: a stroke with an unusable
median still renders and is skipped for practice. A record with no stroke paths at all is rejected and
the `STROKES` tab does not appear for that character.

`MED-071` `[SHOULD]` Stroke data (delivered per `MED-084`; size in `DATA-170`) should be stored as a
compact binary geometry format with one record per character rather than JSON shards that must be
fully parsed to read one character (`DATA-171`). The app reads one stroke pack, `strokes.hzp`: it stays
packed in memory, each character is built when it is drawn, and nothing is unpacked to disk.

#### Practice sheets

`MED-090` `[MUST]` Every word page has a stroke order practice sheet, a PDF drawn by the word page
service on the first request and kept: `/{mode}-{script}/word/{headword}/{reading}/practice.pdf`,
A4, or US Letter with `?paper=letter`. Per distinct character with strokes: the character in a
24 mm box; beside it its reading in its tone colour, a gloss cut to one line, the stroke count and,
when it has two or more, its parts drawn from their own strokes (`纟 + 且`); a numbered strip of
every stroke, the strokes so far in grey, the new one in ink with a ring at its start and an arrow
beside it; then three rows of ten 18 mm 米字格 boxes: traced, fading out (100, 100, 100, 70, 45, 22 %,
then empty), one model then empty. After them the whole word in groups: traced, one model per row,
then from memory. Page one opens with the word drawn from its strokes, its tone-coloured reading, one
badge for HSK level and part of speech (`HSK 3 · Verb & Noun`) and the definition in two lines at
most. Every page ends with a footer: the black-and-white logo, `Shenzhen Dictionary`, `Stroke order
practice · {word} {reading}` (`· page i of n` when there are several) and a 13 mm QR code to the word
page with `Watch it written / Scan to open {word} in Shenzhen Dictionary`. No header, no date, no
name line.

`MED-091` `[MUST]` Pagination never splits a character's block. The word rows go on the last page,
one to four of them as room allows; when even one does not fit there, the last character moves to a
new page with them, except that a one-page word drops them rather than take a second page. Room left
on a page becomes more empty recall rows, given out one at a time from the last block up.

`MED-092` `[MUST]` The STROKES tab ends with `Print practice sheet`. On Android and iOS the sheet
is drawn on the device, offline, from what the app already carries: the entry and each character's
own entry from the dictionary, the bundled stroke data and the bundled Source Sans 3; the layout is
the word page service's, shared Kotlin code (`feature/entry/practice`) with a QR encoder of its own.
Android draws it with `PdfDocument` and opens the system print dialog (print or save as PDF; a
change of paper size there draws it again for that size); iOS draws it in memory with
`UIGraphicsPDFRenderer` and opens the print sheet. The paper starts as Letter where the system region
prints on it (US, Canada, Mexico, the Philippines and Letter countries of Latin America) and A4
elsewhere. The app keeps no file: Android writes the PDF into the print framework's file, iOS hands
it over from memory. It adds no data, only code: 16 KB to the Android APK and about 220 KB of machine code to the iOS
binary (before the App Store's compression), as measured on 2026-12-17. Web opens
szdict.com's sheet (`MED-090`) in a new tab. The word page has the same link as `Print a practice
sheet` under its stroke order.

---

### 8. Asset access patterns

`MED-080` `[MUST]` Assets are addressed by content key, never by scanning: strokes by code point,
example sentences by simplified headword (`MED-046`; traditional headword for Cantonese examples,
`MED-048`), recordings by canonical key
(`MED-005`, `MED-007`), decomposition records by code point or synthetic component id (`DATA-191`). Reading one character's or one headword's record must not require reading
or parsing records for other keys. The storage layout is the data contract's concern (`DATA-170`,
`DATA-171`).

`MED-081` `[MUST]` Asset records already read are cached in memory (bounded) so revisiting an entry or
tab does not read them again.

`MED-082` `[MUST]` Reading an asset never blocks the UI thread and never fails the entry.

`MED-083` `[SHOULD]` The successor should replace whole-shard JSON reads with random-access records
(one seek + one decode per character) so reading one character's strokes does not parse a shard
containing hundreds. See `DATA-171`.

`MED-084` `[MUST]` **Delivery.** On Android and iOS, recorded audio, stroke data, example sentences
(Mandarin and Cantonese) and the `decomposition` pack (`DATA-191`) are installed with the app (bundled, or an install-time asset pack on Play): there is
nothing to download and no network access (`PROD-070`). On Web they are **fetched when needed**:
- the **decomposition data** — the `decomposition` pack, fetched
  whole the first time the Parts section loads — is **stored persistently** after first use and
  **versioned with the dataset** (re-fetched only when its hash in an updated dataset changes,
  `DATA-215`, `ARCH-145`), so the Parts section stays available offline (`ENT-125`);
- everything else (audio, examples, stroke records used only by the STROKES tab) is cached by the
  browser and is not part of the offline set, so offline it may be unavailable.

While a fetch is pending or after it fails, the affected control or section behaves as absent
(`GLB-035`), except audio: TTS stands in while a clip loads or when it cannot be fetched (`MED-010`,
`MED-011`).

### Reading aloud: books, photos and sentences

`MED-100` `[MUST]` **Voices.** On Android and iOS books are read by NeuTTS Mini 1 on the device, in Mandarin and English;
the system's voice reads Cantonese books, books on Web, and any book where the model is missing.

`MED-113` `[MUST]` **The question about the natural voices.** Where the model is a download (`ARCH-210`, `ARCH-212`) and is not
on the device, the first tap on `Read aloud` in a book or on a photo asks `Download the natural voices?` with the size the
platform reports, and nothing is read before the answer:
- `Download` starts it. The question then shows the progress and can be closed; the download goes on, also when the
  page or the app is left. `Use the system voice` reads at once. When it is done the question offers `Listen`, or a
  notice says so if it was closed.
- While it runs, the next tap shows the progress again and never starts a second download, unless the user chose the system's
  voice for the meantime.
- `No thanks` reads with the system's voice and is remembered (`natural_voices_declined`); the download is then in
  Settings (`SET-036`). Deleting the voices there counts as the same answer.
- Closing the question without an answer reads nothing, and the next tap asks again.

It is not asked for the speaker buttons of single sentences, for Chinese in Cantonese mode, whose voice is the system's, or
where the model is part of the app.

`MED-101` `[MUST]` **Where it starts.** Play goes on from the place where it paused if that is still on screen, else it
starts at the first sentence on screen. Tapping a word pauses and moves the place to that word; closing the
sheet or pressing play goes on from it. The page follows the voice until the user scrolls away.

`MED-102` `[MUST]` **Sentences and pauses.** The text is spoken a sentence at a time, the next half minute prepared while one is
heard. So the sentence being heard is always known: it is tinted. The place inside it is approximate, so it is
shown as a line under the text that is strongest at the voice, fades to both sides like a bell curve and flows with
it, never as a mark around one word (user decision 2026-12-27); on a photo it is a soft glow. In a book both show only while the
voice reads: paused, the page looks as if it had never been read aloud, and play still goes on from the same place. A sentence is spoken in one go, which keeps its melody; pauses for learners
are then added in its quietest points: 130 ms after a comma that ends a phrase of a second or more, 220 ms
at ； ： and dashes, 320 ms after a sentence and 550 ms after a paragraph, all longer at a slower speed. The
engine often names a word before its sound is there: a pause waits for the sound on both sides and needs a rest of 40 ms to go
into, else it is left out. A cut inside a word sounds like a dropout.

`MED-103` `[MUST]` Speed and voices follow `SET-032` and `SET-033`; the speed changes at the same pitch, with a method
made for speech that repeats or leaves out whole periods of the voice: Android's player, and `SpeechStretch` on iOS, whose own
time stretch scatters the pulses of a voice and makes it sound like a robot.

`MED-104` `[MUST]` **Screen off.** Reading goes on with the screen locked and the app in the background, with the system's
media controls: title, author, cover, play and pause, and one sentence back or forward. On Android a
`mediaPlayback` foreground service holds it, only while a book is read and for ten minutes after a pause.

`MED-105` `[MUST]` Other sound, a call or unplugged headphones pause it; starting a clip or the microphone in the app does too.

`MED-106` `[MUST]` **Notifications (Android 13+).** The system's question comes with the first tap on `Read aloud`, before the
voice starts; the voice reads whatever the answer. It has no room for a reason, so after a refusal it is not
repeated by itself: the reader's three dots say what notifications are for, with `Allow`, which asks again or opens
the system's settings.

`MED-107` `[MUST]` **No dropouts.** On Android a thread of its own supplies the sound card, with four seconds of speech in
the buffer and the next sentences behind them, so neither the page nor the notification can interrupt the sound. If
the voice itself falls behind, the sound waits once until two seconds are ready instead of stuttering.

`MED-108` `[MUST]` **The place follows the voice out of sight.** While the app is in the background the player saves the
place at every sentence; back in the app, the page goes to where the voice is or stopped.

`MED-109` `[MUST]` **Silence between sentences.** `sentence_pause` (`SET-035`) replaces the pause after a sentence with up to ten
seconds, counted on the listener's clock whatever the speed; it is never shorter than the pauses of `MED-102`. With
`match_sentence_length` the silence lasts as long as the sentence did, so it can be said again. While it lasts, a ring
runs around the pause button; pausing then goes on with the next sentence.

`MED-110` `[MUST]` **A photo read aloud.** A sentence printed over several lines is spoken as one: a full line followed by one
of the same size, direction and edge right behind it goes on in it. Headings, signs and the items of a menu end with
their line. The reading keeps its place when lines are corrected or converted.

`MED-111` `[MUST]` **One voice for everything longer than a word.** Sentences in Search, Reading, OCR, grammar lessons and entries
are read by the voices of `MED-100`, with the speed and pauses of the settings, a sentence at a time. Words keep their recorded clips.
Cantonese and Web use the system's voice. Only one of a book, a photo and a sentence is read at a time.

`MED-112` `[MUST]` **The voice of the language.** In a photo and in a passage every sentence is read by the voice of its own language
(`SET-032`), also when it is prepared ahead: English when it has at least as many Latin words of two letters or more as Chinese
characters, else Chinese; pinyin is Chinese, and numbers alone follow the rest of the text. A translation on the next line starts a new
sentence. A line that has a label in one language and then in the other (`安全出口 EMERGENCY EXIT`) is two sentences;
English words inside a Chinese sentence stay with the Chinese voice. A book keeps the one language of its details (`TXT-121`).

---

### Deferred (post-v1)

Character origins are deferred in their entirety; these IDs are reserved and not normative in v1.
Where they mention IDS layout, components and component taps, they mean the origin card's own
presentation; v1 decomposition is specified separately (`ENT-120`…`ENT-125`) and does not wait for
them.

- `MED-050` `Character origin` section in the DICT tab.
- `MED-051` Origin card contents (IDS layout, components, definition, etymology, historical glyphs,
  provenance).
- `MED-052` Tappable component chips.
- `MED-053` IDS structural rendering.
- `MED-054` Lazy decoding of historical glyph images.
- `MED-055` Component tap opens a nested route or a search.
- `MED-056` Cancellation of obsolete component lookups.
- `MED-057` Bounded component-origin preloading.
- `MED-058` Origins asset delivery and glyph re-encoding.
