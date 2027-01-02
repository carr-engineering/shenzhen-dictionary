# 06 — HSK, Settings and Platform Integration

## HSK

Read [02 — Global Conventions](02-global-conventions.md) first. The reference app has **known data
bugs** in this area; do not reproduce them (see `HSK-026`, `HSK-027`, `HSK-056` and `HSK-067`).

---

### 1. Scope

`HSK-001` `[MUST]` The HSK feature browses the official HSK vocabulary syllabus in its **HSK 3.0,
2026 update** edition (`HSK-003`), grouped by level, and links **every** syllabus word to its canonical
CC-CEDICT entry (`HSK-050`) — or, for the rare word CC-CEDICT lacks, to an **HSK parser patch** entry
(`HSK-051`) — in Cantonese mode, to the Cantonese dataset's copy of that entry (`HSK-090`). It also
lists the syllabus **recognition characters** by character level (`HSK-098`). The syllabus data comes
from the HSK syllabus parser (`HSK-003`, `PROD-095`); the app's pipeline does not re-parse the syllabus or
re-implement the word-to-CC-CEDICT join.

`HSK-002` `[MUST]` HSK is available in **both dictionary modes**. The HSK page (`SRCH-116`)
and HSK badges (`HSK-040`) appear in Mandarin and in Cantonese mode alike; the syllabus, its levels
and its per-level row counts are the same in both. Cantonese-mode specifics (readings, definitions,
ordering, linking): `HSK-090`…`HSK-094`, `HSK-096`. *(Decided: `Q-030`.)*

`HSK-003` `[MUST]` Levels are `1..7`, where level `7` represents the combined band **7-9** and is
always labelled `HSK 7-9`. The word list follows the **HSK 3.0, 2026 update** syllabus (syllabus
published 2025-11, in force 2026-07: 新版HSK考试大纲（词汇、汉字、语法）, Chinese Testing International
(CTI)). Vocabulary per level: L1 300, L2 200, L3 500, L4 1,000, L5 1,600, L6 1,800, L7-9
5,600 — cumulative 300 / 500 / 1,000 / 2,000 / 3,600 / 5,400 / 11,000 words. A syllabus word is
identified by **word + syllabus pinyin + homograph index**: 82 rows carry a homograph index
(`本1`/`本2` style, kept as a suffix of the parser's `word` column) and 61 polyphones appear twice with
different pinyin (还 hái / huán), so neither the word alone nor (word, pinyin) is a key; the parser's
`word_index` (the word's position in the syllabus) together with `level` identifies a row. After de-duplication (`HSK-027`) each level's new-word count must match these figures in storage; the
pipeline's validation gate checks them (gate 8 of `DATA-200`). A word can have **several HSK levels**, each with its own part of speech (grammatical
class, e.g. 动、名) from the syllabus: 102 words carry an **extra bracketed level** for one part of
speech or sense (半 is level `1（4）` with POS `数、（副）`: numeral at level 1, adverb at level 4),
which the parser emits as one row per level sharing the `word_index`; the lowest level is the word's
main level. The extra level is stored with its part of speech (`extra_levels`, `DATA-120`) and shown
as an additional badge (`HSK-080`). The grid lists and counts the word at every assigned level, for
totals of 300 / 204 / 507 / 1,019 / 1,638 / 1,815 / 5,622. 495 words (phrases, chengyu) have no part of speech (`HSK-082`). Only facts are stored — word
→ level and per-level part-of-speech tags, and the character levels (`HSK-098`); the official
syllabus document is not redistributed, and CTI and the parser repository are cited as the sources
(`SET-040`). *(Decided: `Q-110`, `Q-102`.)*

**Source** (`PROD-095`). The syllabus data comes from the project owner's parser repository,
[`Punpuf/hsk-syllabus-vocabulary-parser`](https://github.com/Punpuf/hsk-syllabus-vocabulary-parser)
(code MIT; CC-CEDICT-derived data CC BY-SA 4.0), which parses the official syllabus PDF and links each
word to CC-CEDICT. The pipeline consumes its outputs at a **pinned version** (lock file or submodule;
the pinned commit is recorded in the dataset `sources`, `SET-042`): `hsk_word_list.tsv` — columns
`word_index`, `level`, `word`, `pinyin`, `part_of_speech`, `pinyin_numbered`, `pinyin_cc-cedict`,
`traditional_cc-cedict`, `definition_cc-cedict` — and `report.md`, plus its `data/disambiguation.tsv`
and `data/cedict_patch.u8` (`HSK-051`). The same repository provides (as it is extended) the
**recognition** and **writing character lists** (`HSK-098`), the **grammar rules per level** and the
integration of external **grammar-lesson sources per level** (`HSK-100`). Upgrading the syllabus data
means moving the pin; corrections are made in the parser repository, never patched locally.

---

### 2. Level navigation

`HSK-010` `[MUST]` The page shows **one level at a time** (user decision 2027-01-02; before, all levels followed each other in one grid).

`HSK-011` `[MUST]` **Level menu.** The page's title is the level, `HSK 2`, with an arrow, in the bar beside the back arrow. It opens a menu of the
levels, each in its colour (`GLB-065`) with the number of its words at the end, the chosen one on its tint; then, under a line, `More grammar` with its number (`HSK-104`).

`HSK-012` `[MUST]` Choosing a level keeps the tab and shows that level's list where it was left.

`HSK-014` `[MUST]` The grid starts 8 dp below the bar; its bottom padding is the bottom safe inset plus 16 dp.

`HSK-015` `[MUST]` Cards always show their readings; the pronunciation toggle (`GLB-120`) is for passages and is not on this page.

`HSK-016` `[MUST]` Each level has three tabs, **Words**, **Characters** (`HSK-098`) and **Grammar** (`HSK-100`), in both modes,
each with the number of its items in a round badge (`HSK-021`). A swipe changes the tab too. The tabs are as wide as what they say, with the rest of the
width shared out evenly; where that is not enough the text shrinks, to 70 % at most. Words is the default on a cold
start. Every list of every level keeps its own scroll position; level, tab and positions last
for the session (`GLB-050`) and are not persisted across launches (`HSK-070`). A line with the words known at the left and the total
at the right follows with the known words (technical brief of 2027-01-02, not yet approved); the page never repeats the level's name.

`HSK-017` `[MUST]` **A–Z rail.** The words and characters have a vertical rail of letters in the grid's end margin
(28 dp, so it covers no card): the initials of the readings present in the list, and only those; `#` last for Cantonese rows
without a reading. Pressing or dragging on it, by touch or mouse, jumps the grid to the first card of the letter and shows the
letter in a bubble beside the finger. The letter at the top of the grid is marked in the level colour as the grid scrolls. When
the height is too small for every letter, some are left undrawn but stay reachable. To assistive technology it is one slider.

---

`HSK-106` `[MUST]` **Known.** Above the words of a level stand `{0} words known` on the left and `{0} in total` on the right; what counts as known is
`KNOW-001`. The level itself is not repeated there.

### 3. Grid and cards

`HSK-020` `[MUST]` A staggered (masonry) vertical grid with as many columns as fit, one to four: each at least 270 dp wide, 8 dp
apart, beside the margins (16 dp, and 28 dp on the rail side, `HSK-017`). A phone has one, a phone held sideways two, a large tablet
four, and one while something is open beside it (`GLB-127`). Cards contribute 4 dp of vertical padding above and below for an
8 dp gap between successive cards.

`HSK-021` `[MUST]` The numbers of the menu and of the tabs are the syllabus membership counts (`507`), not the number of cards.

`HSK-022` `[MUST]` Each word card is the shared entry card (`ENT-070`) with:
- the linked canonical dictionary entry's content, its reading always shown (`HSK-015`);
- container colour = the level's paper tint (`GLB-065`);
- merge grouping **not** applied (each syllabus row is its own card);
- an HSK badge footer showing the levels the entry belongs to, its character level included —
  level badges only, never the grammatical class (`HSK-041`);
- the "+ N more words within" footer of every card with words inside its headword (`ENT-073`),
  with the exact count, opening the rows inside the card.
Character cards (`HSK-098`) have the same structure.

`HSK-024` `[MUST]` Tapping a card opens its linked entry's detail (`ENT-010`).

`HSK-025` `[MUST]` Each card's play button reflects the real availability of pronunciation
audio for the canonical entry.

`HSK-026` `[MUST]` Grid item keys must be unique and stable across scrolling. **The tuple
(level, word, reading) is not unique** in the source data — the reference HSK data contains 14
collisions (for example 局 and 料 each appear twice within level 6, and level 7-9 has six more)
because the syllabus lists a word once per part of speech. Keys must come from a per-row stable
identifier supplied by the dataset (`DATA-120`). Duplicate keys crashed the reference app on level 6
before it was patched.

`HSK-027` `[MUST]` Beyond keying, the successor must **de-duplicate the rows themselves**: one card
per syllabus word (word + pinyin + homograph index, `HSK-003`) per level, with the parts of speech
for that level merged into that level's entry-detail badge (`HSK-041`, `HSK-043`). The reference app
still renders two identical cards for 局 in level 6. Homograph rows of one level that link to the same
dictionary entry render as **one** card (their parts of speech merge in the entry-detail badge); the
count in the menu and on the tab (`HSK-021`) still reports the
syllabus word count.

---

### 4. Ordering

`HSK-030` `[MUST]` Within a level, rows are ordered **alphabetically by pronunciation** (Pinyin in
Mandarin mode; Jyutping in Cantonese mode, `HSK-093`), using this comparator:
1. plain (toneless) reading of the linked **canonical dictionary entry**;
2. numbered reading;
3. display (marked) reading;
4. the word itself;
5. the row's stable key.

`HSK-031` `[MUST]` Pronunciation strings are normalised for sorting: trimmed, lowercased, `u:` and
`ü` folded to `v`, whitespace runs collapsed.

`HSK-032` `[MUST]` The ordering key must be **precomputed** in the dataset (`DATA-121`) so the client
performs a plain sort — or, better, reads rows already in order — rather than deriving readings for
11000 rows at load time.

---

### 5. HSK metadata elsewhere in the app

`HSK-040` `[MUST]` An entry's HSK **word** levels appear as outlined badge pills in: search result
cards, compact rows (related rows), sheet rows, HSK cards, the Word of the Day card (`SRCH-115`) and
the entry-detail header, in both dictionary modes. Pill text is `HSK n` (or `HSK 7-9`); on every card
and row the pill shows the level only, never the grammatical class (`HSK-041`). An entry's levels include its direct syllabus levels, its extra bracketed
levels (`HSK-003`) and levels received through variants (`HSK-097`); all render identically.

`HSK-041` `[MUST]` In the **entry-detail header only**, every word level the entry has is shown, each badge
carrying the grammatical class (part of speech) for that level: `HSK 1 • Measure word`, `HSK 4 •
Adverb`. A word level with no part of speech (`HSK-082`) shows the level alone. The character level
(`HSK-098`) joins the word levels: badges are in ascending level order, and a character level adds
`Character` as one more class of that level (`HSK 1 • Measure word & Character`), or reads `HSK 1 •
Character` when the word has no level 1. On cards and rows the character level is one more plain
`HSK n` badge, merged with a word level of the same number (白: `HSK 1`, `HSK 5`).

`HSK-042` `[MUST]` Part of speech is **per level**, not per entry: 点 is 量 (measure word) at level 1
and 动 (verb) at level 2. Aggregating across levels is a bug.

`HSK-043` `[MUST]` Where a level has several rows for one entry (per-part-of-speech rows), the parts
of speech for that level are de-duplicated and joined, then translated for display.

`HSK-044` `[MUST]` Part-of-speech (grammatical class) translation table, from the syllabus tokens in
the parser's `part_of_speech` column to English labels, used only by the entry-detail badge
(`HSK-041`):
名 Noun · 动 Verb · 形 Adjective · 副 Adverb · 量 Measure word · 数量 Quantifier · 数 Numeral ·
连 Conjunction · 代 Pronoun · 介 Preposition · 助 Particle · 叹 Interjection · 前缀 Prefix ·
后缀 Suffix · 拟声 Onomatopoeia. Combined values arrive joined by `、` and render joined by ` & `
(`动、副` becomes `Verb & Adverb`). Unknown tokens pass through verbatim; blank input yields no label.
Labels are shown in the UI language (`GLB-100`), so the table carries Chinese labels as well as
English ones.

`HSK-045` `[SHOULD]` The translation table belongs in the dataset (`DATA-122`) so a new part-of-speech
token does not require an app release.

`HSK-097` `[MUST]` **HSK levels propagate through variants.** When a syllabus word's linked entry is
related to another entry by a **plain variant** (`variant of`), **old variant** (`old variant of`) or
**erhua variant** (`erhua variant of`) relation, in either direction — the other entry is a variant
of the HSK word, or the HSK word is itself a variant of the other entry — the other entry receives
the HSK word's levels and per-level parts of speech. Propagation follows up to **two hops** (this
covers every chain in the current data); other variant kinds do not propagate. An entry with its own
direct syllabus level keeps only its direct levels; when an entry receives different levels through
several HSK words, it takes the **lowest**. The badge is **identical** to a direct HSK word's badge
(`HSK-040`, `HSK-041`) everywhere badges appear. The **HSK grid lists only syllabus words** (and the
widget and Word of the Day draw only from them, `HSK-096`): propagated entries never appear as grid
cards. Computed in the pipeline (`DATA-193`, `PIPE-082`), per dataset — in Cantonese mode the
Cantonese copies of those entries carry the same badges (`HSK-094`). Current data: 3,716 CC-CEDICT
entries carry 3,767 variant relations (plain 2,709, old 723, erhua 258, other); propagation gives 630
extra entries a level (622 at hop 1, 8 at hop 2) — 370 single characters, mostly obscure old forms
(宍 → 肉), and 260 words (抵銷 → 抵消, 骨董 → 古董, 39 erhua forms); 2 receive conflicting levels.

---

### 6. Relationship between HSK data and dictionary records

`HSK-050` `[MUST]` **Every** syllabus row is linked **during preprocessing** to exactly one
**primary** canonical dictionary entry — a CC-CEDICT entry, or an HSK parser patch entry for a word
CC-CEDICT lacks (`HSK-051`). The link is the one the HSK syllabus parser resolved (`HSK-003`): its
`pinyin_cc-cedict` and `traditional_cc-cedict` columns, with the row's simplified word, identify the
entry; the pipeline does not re-match words itself. Where one simplified word stands for several
traditional words that CC-CEDICT lists as separate entries with the same reading (后/後, 回/迴,
干/乾/幹), the row also links the others; the parser's entry is primary (the card, ordering and widget
use it), and every linked entry carries the HSK badge. There are no unlinked rows, no fallback cards
and no syllabus-sourced entries. The app performs **no** joining at runtime.

`HSK-051` `[MUST]` The parser resolves each row in this order: (1) exact match on numbered pinyin;
(2) a **unique** tone-insensitive match (`HSK-052`); (3) a disambiguation override from the parser's
`data/disambiguation.tsv` (e.g. 口哨儿 → 口哨, 嗯 `ǹg` → `en4`, ties between several candidates);
(4) a fallback to the parser's patch file `data/cedict_patch.u8` (CC-CEDICT format) for the few words
CC-CEDICT lacks (e.g. 精彩纷呈); (5) anything still unresolved is a **hard error** in the parser.
Patch entries are merged
into **both** datasets as entries of a labelled source, **"HSK parser patch"** (CC BY-SA 4.0,
`SET-040`), and are used for nothing else. **Variant-only words** (e.g. 一点儿 → 一点, 辞典 → 词典,
where the resolved entry's only sense is a variant cross-reference) link to that variant entry, and
their card shows the definitions of the variant's target entry. *(Decided: `Q-121`.)*

(Cantonese dataset: `HSK-090`.)

`HSK-052` `[MUST]` The syllabus and CC-CEDICT disagree on tones for 246 of the 11,000 words, because
the syllabus writes **tone sandhi and neutral-tone conventions** that CC-CEDICT does not (148 一/不
sandhi rows, about 99 neutral-tone conventions):
`不客气 bú kè qi` vs `bù kè qi`; `一半 yíbàn` vs `yī bàn`; `那边 nàbiān` vs `nà bian`;
`学生 xuéshēng` vs `xué sheng`. Some rows carry two readings separated by `/` (`谁 shéi/shuí`). This
is why the parser's resolution falls back to tone-insensitive matching (`HSK-051`); the pipeline
relies on the parser's resolved `pinyin_cc-cedict`, never on the syllabus pinyin.

`HSK-053` `[MUST]` The app **displays the canonical dictionary reading** for linked rows, not the
syllabus reading, so the same word reads identically everywhere in the app. Like every reading, it is
shown or hidden per `GLB-120`. The syllabus reading is used only by the parser's join (`HSK-051`,
`HSK-052`); it is never shown anywhere, in either mode. *(Decided: `Q-031`; former `HSK-054` and `HSK-095` removed.)*

`HSK-055` `[MUST]` CC-CEDICT (Mandarin) and CC-Canto (Cantonese) — plus the HSK parser patch entries
for the words CC-CEDICT lacks (`HSK-051`) — are the **source of truth for definitions**. Syllabus glosses and the parser's `definition_cc-cedict` column are neither kept in the dataset
nor shown anywhere: every card shows its linked entry's dictionary definitions. *(Decided: `Q-032`.)*

`HSK-056` `[MUST]` The build **fails** on **any** row that does not resolve to an entry of the dataset
being built — zero allowance — in either dataset, and lists every offending row in its report. The
pipeline verifies independently of the parser: every row's resolved entry (or patch entry) exists in
the dataset, the per-level counts (`HSK-003`, gate 8 of `DATA-200`), and the Cantonese-dataset join
(`HSK-090`). The reference dataset silently shipped 9 unlinked rows — 新媒体, 新能源, 不予, 精彩纷呈,
居于, 口哨儿, 两翼, 压轴, 致力于 — which appeared in the grid as dead, untappable cards; with the parser
all resolve (口哨儿 through `disambiguation.tsv`, 精彩纷呈 through `cedict_patch.u8`). A new syllabus
or CC-CEDICT release that leaves a row unresolved is fixed in the parser repository (a disambiguation
override or, only when CC-CEDICT lacks the word, a patch entry) and a new pin, never by shipping the
row unlinked.

---

### 7. Loading behaviour and performance

`HSK-060` `[MUST]` The HSK data loads **on first navigation** to the destination, not at app start.

`HSK-061` `[MUST]` Each list (one of a level) loads when it is first shown, and is cached for the lifetime of the dataset generation. Leaving
and returning to the destination must not reload or rebuild it.

`HSK-062` `[MUST]` Replacing the dataset (mode switch, dataset replacement) invalidates the cache and
any in-flight load.

`HSK-063` `[MUST]` Loading state: the title, the menu and the tabs are there at once, the counts as soon as they are read, and the
grid renders shape-matched placeholder cards of varied heights (138/164/124/178/146/156/132/172 dp)
with `bgSoft` bars, non-scrollable. It cross-fades (200 ms in) into the real content; the placeholder
is not re-shown for a warm return.

`HSK-064` `[MUST]` `No HSK data` (or the error text) is shown centred when the load produced nothing.

`HSK-065` `[MUST]` Cold and warm entry targets: `PERF-040`. The reference implementation reads all
11105 rows, JSON-parses each row's definitions, hydrates about 11000 dictionary entries (each with
its own JSON parsing), builds the sort model, **and** computes audio availability for every entry
before showing anything — tolerable on a fast desktop, multiple seconds on a phone.

`HSK-066` `[MUST]` The successor must render the grid from a **pre-ordered, pre-projected** row table
(`DATA-120`) containing everything the card needs, and must resolve audio availability lazily per
visible card.

`HSK-067` `[MUST]` The load must not fail wholesale because of one bad row. The reference
implementation threw when any linked id was missing from the dictionary, taking down the whole
screen. Linkage is guaranteed at build time (`HSK-056`) and cards render from the pre-projected row
table (`HSK-066`), so the grid never depends on resolving entries at load; a card whose entry
nevertheless fails to open on tap shows the entry error state.

---

### 8. Persistence

`HSK-070` `[MUST]` The grid scroll position survives configuration change within a session
(`GLB-050`) but is not persisted across launches.

`HSK-071` `[MUST]` No per-level "last viewed" preference is persisted. The destination always opens at
level 1 on a cold start.

`HSK-072` `[MUST]` The home-screen widget keeps its own persisted level mask per widget instance
(`SET-061`).

---

### 9. Edge cases (all `[MUST]`)

`HSK-080` A word belonging to several levels shows one badge per level, ascending.

`HSK-081` A level with zero rows after de-duplication is omitted from the menu.

`HSK-082` A syllabus row with an empty part of speech contributes no part-of-speech label.

`HSK-083` A syllabus row whose two `/`-separated readings resolve to different dictionary entries must
resolve to one card in the pipeline (preferring the more frequent reading) and record the alternative.

`HSK-084` Tapping a card replaces what was opened from the list before; the list stays under it (`GLB-127`).

`HSK-085` Switching dictionary mode while the HSK page is open keeps the user on it. The
grid is rebuilt from the new mode's dataset (`HSK-062`); the previous grid stays visible but inert
until the new one replaces it (`GLB-030`); the level and the tab stay.

---

### 10. HSK in Cantonese mode

`HSK-090` `[MUST]` The Cantonese dataset carries its own HSK row table: each row links to the
Cantonese dataset's **copy of the same CC-CEDICT entry** the Mandarin row links to (`HSK-050`,
`DATA-187`) — the Cantonese entry whose Mandarin block carries that CC-CEDICT entry. Every CC-CEDICT
headword — and every HSK parser patch entry (`HSK-051`), carried like a CC-CEDICT entry — is present in the
Cantonese dataset (a headword with no Jyutping as a no-reading entry, `DATA-182`), so every row
links. Where several Cantonese entries carry the CC-CEDICT entry (one per
Jyutping reading, `DATA-184`), the pipeline picks one deterministically (the most frequent, then the
lowest id) and records the decision. The app performs no joining at runtime (`HSK-050`); the build
fails on any unlinked row (`HSK-056`).

`HSK-091` `[MUST]` Per-level row counts, levels, de-duplication and parts of speech are identical in
both modes (`HSK-003`, `HSK-027`, `HSK-042`); only the linked entry differs.

`HSK-092` `[MUST]` Cards in Cantonese mode show the linked Cantonese entry's **Jyutping**
(visibility per `GLB-120`) and its definitions **Cantonese-first**, with Mandarin-sourced definitions
as fallback, labelled by provenance (`PROD-045`). A card whose linked entry has no Cantonese reading
shows the `No Cantonese reading` note in place of the Jyutping and the entry's Mandarin senses
(`ENT-116`, `Q-115`).

`HSK-093` `[MUST]` In Cantonese mode rows are ordered by the linked entry's **Jyutping** with the
`HSK-030` comparator; rows whose linked entry has no Cantonese reading (`Q-115`) sort after the
Jyutping rows of their level, by the Pinyin of their linked CC-CEDICT entry. The sort key is
precomputed in the Cantonese dataset (`DATA-121`, `DATA-187`).
*(Decided: `Q-114`.)*

`HSK-094` `[MUST]` Entry badges in Cantonese mode (`HSK-040`, `HSK-041`) derive from the Cantonese
HSK row table, so an entry shows the same levels and per-level parts of speech as its Mandarin
counterpart.

`HSK-096` `[MUST]` The widget (`SET-060`) and the Word of the Day card (`SRCH-115`) draw from the HSK
row table of the active mode's dataset.

---

### 11. HSK characters

`HSK-098` `[MUST]` Besides the words, the HSK 3.0, 2026 update syllabus lists characters (汉字) by
level: **3,088 recognition characters** (认读字: L1 246, L2 125, L3 284, L4 441, L5 431, L6 413, L7-9
1,148) and **1,200 writing characters** (书写字, a subset: L1-2 100, L3-6 150 each, L7-9 500). Both
lists come from the HSK syllabus parser repository at its pinned version (`HSK-003`, `PROD-095`); the
pipeline stores them as data (the `hsk_char` table, `DATA-194`) and validates the per-level counts. A
character's level equals the first word level containing it for 3,085 of the 3,088 (exceptions 店,
饺, 留); 1,503 characters are also single-character syllabus words, 414 of which have a word level
different from the character level (白: character level 1, word level 5), and 1,585 occur only
inside longer words. *(Decided: `Q-120`.)*

- **Characters list.** The **Characters** tab of a level (`HSK-016`) lists its recognition
  characters in the layout of the words. Each card is the shared entry card (`ENT-070`) of the character's
  single-character entry in the active mode's dataset (the pipeline picks one deterministically when
  there are several, most frequent first, and records it), with its reading and definitions as on any
  card, ordered by the `HSK-030` comparator (Jyutping in Cantonese mode, `HSK-093`), precomputed. The
  card shows its merged levels (`HSK-041`). Tapping opens the entry detail (`ENT-010`). The view loads
  on first display and is cached like the word grid (`HSK-060`…`HSK-062`); the build fails if a
  recognition character resolves to no single-character entry.
- **Character level.** On entry detail and cards the character level is shown among the word
  levels, as `HSK-041` describes, never as a separate badge first. Character levels are independent of word-level filtering,
  grouping, variant propagation (`HSK-097`) and Word of the Day selection.
- **Writing characters** are kept as data only (the `writing` flag); v1 has no UI for them.

---

### 12. Grammar

`HSK-099` *Replaced by* `HSK-100`…`HSK-104`.

`HSK-100` `[MUST]` **Grammar view** (decided 2026-12-23). The third list of each level (`HSK-016`) has
the 593 grammar points of the HSK 3.0, 2026 update syllabus (L1 70, L2 78, L3 96, L4 95, L5 70, L6 50, L7–9 134)
in syllabus order, from `packs/grammar.db`. The syllabus and its lessons are Mandarin, but the view is there in
both modes, like the syllabus words (user decision 2026-12-23). The list's tab counts the points of its level.

`HSK-101` `[MUST]` **List.** Each run of one syllabus category has a small label (Morphemes, Word classes …), and
each point one card: the point in the active script and its description in the interface language on the
level's tint, then its lessons, one row each. Three lessons show, the rest behind `{0} more lessons`; a
single extra row is shown instead of the button. A lesson may belong to several points. A point without a
lesson (175 of the 593, `PIPE-083`) is only its Chinese and description. The grid's columns are those of the other views. There is no A–Z rail.

`HSK-102` `[MUST]` A lesson row opens the lesson (`ENT-160`). A point tapped on a lesson shows the grammar of its level
at that point, beside the lesson when the list is open beside it.

`HSK-103` `[MUST]` **Website.** `/zh/hsk/{level}` has the same list after the characters (`#grammar`; each point
at `#g{id}`), all lessons shown, with its count among the page's figures.

`HSK-104` `[MUST]` **More grammar** (user decision 2027-01-02). The lessons that belong to no grammar point of the syllabus (138) are the
last choice of the level menu, under a line: one list without tabs, by title, each lesson a row with its title. There is no grammar page outside HSK.

---

## Radicals

Built 2027-01 (user decisions 2026-12-31 and 2027-01-02). The 214 radicals of the Kangxi dictionary with every character of the
dictionary that is filed under them, in both modes. The radical of a character and its strokes come from the stroke library's
table, like those of the entry page; the characters with an entry are 24,244, the other 972 of the table are left out.

`RAD-001` `[MUST]` **The radicals.** One page (`SRCH-116`, `GLB-127`) with a row for each radical: the form most of its characters have
(氵, not 水), its reading, the other forms in `muted`, its name in English, and the number of its characters. The reading is always shown.

`RAD-002` `[MUST]` **Order.** A switch in the bar: `A to Z` (the default, by reading, then tone; radicals without a reading last
under `#`) with a heading per letter, or `Strokes` with a heading per number of strokes. 艹 and 辶 count 3 strokes, 阝 2.

`RAD-003` `[MUST]` The rail of `HSK-017` stands at the side of both lists, with the letters or the numbers of strokes.

`RAD-004` `[MUST]` **Search.** A field above the list finds radicals by the beginning of a word of their name, by their reading without the tone
(`ü` or `v`), by any of their forms, and by **any character**: then the radical it is filed under is shown with `没 is filed here`, and opens at that
character. The field is empty on every new visit.

`RAD-010` `[MUST]` **One radical.** Its form, reading, other forms, name, strokes and number of characters, with a play button; under it
every character filed under it, by the number of strokes beside the radical: `The radical itself`, `+1 stroke`, `+2 strokes` …, each with how many
there are, most used first. A row has the character and its reading in tone colours, its meaning on one line and, where it differs, the form of the other
script at the end. A tap opens the character's entry. The rail has the numbers of strokes.

`RAD-011` `[MUST]` The characters follow the script setting: a character is listed in the viewer's script, under that form's radical.

`RAD-012` `[MUST]` A list of a thousand characters opens at once: the cards are read as their rows come into view.

---

## Settings and Platform Integration

---

### 1. Settings screen

`SET-001` `[MUST]` Settings is **not** a primary destination (`PROD-050`). It is reached from the
`Settings` card on the empty Search screen (`SRCH-116`) and from the route `/settings` (`GLB-110`),
and opens as a pushed route (`SET-005`). It is a scrolling list with a `Settings` heading, sections
separated by 18 dp, 20 dp horizontal padding, and status/nav-bar insets applied.

`SET-002` `[MUST]` Settings is divided into sections (user decision 2026-12-27): a title, and below it one card with everything
that belongs to it. A new setting goes into the section of its subject, never between two of them. In order:

| Section | Control | Type | Options / default |
|---------|---------|------|-------------------|
| – | Widget card | card or row | Android/iOS only (`SET-026`) |
| Language | Dictionary | segmented | `中文 Mandarin` / `粵語 Cantonese` — default Mandarin |
| | Default script | segmented | `简体` / `繁體` — default Simplified (Mandarin), Traditional (Cantonese) |
| | App language | selector | `System` / `English` / `简体中文` / `繁體中文` — default System (`SET-018`) |
| Appearance | Theme | segmented | `Light` / `Dark` / `Auto` — default Auto |
| | Text size | five steps | `Default` / `Large` / `Larger` / `Very large` / `Largest` — default Default (`SET-027`) |
| Characters and tones | Preview | live card | `SET-025` |
| | Tone coloring | switch | default on; its line says it applies everywhere in the app |
| | Stroke order speed | segmented | `Slow` / `Normal` / `Fast` — default Normal (`SET-024`) |
| Sentences and texts | Example | live sentence | `SET-037` |
| | Show pronunciation | switch | default on (`SET-017`) |
| | Only for words I don't know | switch | default on (`SET-030`) |
| | Not for words made of characters from my HSK level | switch | default on (`SET-030`) |
| | Reading boundaries | switch | default on |
| Words you know | Your HSK level | segmented | `None` / 1 … 6 / 7–9 — default None (`SET-047`) |
| | Known from reading after | segmented | 5 / 10 / 20 times / never — default 10 (`KNOW-010`) |
| Search history | Keep search history, Delete all | | `HIST-003` |
| Your data | Export, Import, Delete everything | | `USER-010` — Android/iOS only |
| Reading aloud | Speed, pauses, voices | | `SET-032`, `SET-033`, `SET-035`; voices only where there are some to choose |
| Camera and subtitles | Save photos to gallery | switch | default off (`CAM-080`) — Android/iOS only |
| | Start listening when Subtitles opens | switch | where Subtitles is available; the section is named after what it has |
| Downloaded dictionaries | Mandarin, Cantonese, English | button | whether it is stored in the browser (`SET-038`) — Web only |
| Downloaded models | each model | button | whether it is on the device (`SET-036`) — Android/iOS only |
| About & Attribution | | | `SET-004` |

`SET-003` `[MUST]` Changing any setting takes effect immediately and is persisted immediately; there is
no Save button.

`SET-004` `[MUST]` The last section is `About & Attribution`, with the app version
(`YYYY.MM.DD-X`, see the release section of [08 — Engineering](08-engineering.md)), the **dataset
version** of the active dataset (source versions + pipeline commit, `PIPE-166`), an explanatory
paragraph, and three rows: the **open-source library licences** dialog (`SET-043`), `Data sources` with one card per bundled
data source or model (`SET-040`), and last the `Privacy policy` (`SET-090`), which is linked nowhere else in Settings. About & Attribution also credits the author and links to an email draft with a subject,
greeting, app name, platform and version in the current UI language. Long-pressing the version opens
the developer screen (`ARCH-171`); there is no other entry point to it.

`SET-005` `[MUST]` Settings opens as a route pushed over the Search destination: a top bar with the
`Settings` title and a back/up control. On compact layouts the bottom navigation bar is hidden while it is open (it covers the bar like any full-screen route); on medium and expanded layouts the rail stays, with Search selected. On Web, Settings is instead a top-level destination (`PROD-050`).
Back (`PROD-056`) and up pop it, returning to the empty Search screen with its state intact
(`GLB-050`). Switching primary destination dismisses it (`PROD-055`). Changing the dictionary mode or
script from Settings keeps Settings open; Search underneath refreshes (`PROD-043`). On expanded
widths Settings is a single pane constrained to the readable width (`GLB-067`). Settings exists on
every platform, including Web.

---

### 2. Persisted settings

`SET-010` `[MUST]` Persisted keys and semantics:

| Key | Type | Default | Notes |
|-----|------|---------|-------|
| `dictionary_mode` | enum | `mandarin` | `PROD-040` |
| `script` | enum | `simplified` | per mode (`SET-011`) |
| `ui_language` | enum | `system` | `system` / `en` / `zh-Hans` / `zh-Hant` (`SET-018`) |
| `theme_mode` | enum | `system` | |
| `text_size` | enum | `default` | `default` / `large` / `larger` / `very_large` / `largest` (`SET-027`) |
| `tone_colors` | bool | `true` | `GLB-066`; applies to Reading passages, OCR text and the Voice transcript, including converted text (`TXT-081`…) |
| `show_pronunciation` | bool | `true` | global reading visibility (`SET-017`, `GLB-120`) |
| `hsk_level` | int | `0` | 0–7 (`SET-047`); with the three below kept in the user's database too (`USER-003`) |
| `points_to_know` | int | `10` | 5 / 10 / 20, 0 for never (`KNOW-010`) |
| `keep_history` | bool | `true` | `HIST-003` |
| `default_word_list`, `default_sentence_list` | id | `0` | where the star saves to; 0 is the list everybody has (`LIST-002`) |
| `pronunciation_only_unknown` | bool | `true` | `SET-030`; an older `pronunciation_above` becomes the HSK level |
| `pronunciation_by_characters` | bool | `true` | `SET-030` |
| `book_show_pronunciation`, `book_pronunciation_only_unknown`, `book_pronunciation_by_characters`, `book_show_boundaries` | as the app's | blank | blank follows the app (`SET-039`) |
| `book_page` | enum | `paper` | `paper` / `white` / `sepia` / `green` / `custom` (`SET-040`) |
| `book_page_color` | `hue,strength,contrast` | blank | the custom page colour (`SET-045`); blank until one was chosen |
| `practice_results` | text | blank | how practised sounds and syllables went (`SET-046`) |
| `practice_sentences` | lines | blank | the learner's own sentences to say (`VOICE-114`) |
| `book_tone_colors` | as the app's | blank | blank follows `tone_colors` (`SET-039`) |
| `word_export` | the choices of `TXT-144`, joined by commas | blank | blank until words were exported once |
| `book_text_size` | int | `3` | step of the reader's text size, 18–38 sp (`SET-031`) |
| `book_voice_chinese`, `book_voice_english` | string | first voice | `SET-032` |
| `book_speed` | int | `100` | 70 … 200 in steps of 10 (`SET-033`) |
| `sentence_pause` | int | `0` | half seconds, 0–20 (`SET-035`) |
| `match_sentence_length` | bool | `false` | `SET-035` |
| `natural_voices_declined` | bool | `false` | reading aloud does not ask about the natural voices any more (`MED-113`) |
| `book_folder_asked` | bool | `false` | `SET-034` |
| `show_boundaries` | bool | `true` | word-boundary underlines on Reading passages, books (`SET-039`), OCR text and the Voice transcript, including converted text (`TXT-081`…) |
| `input_method` | enum | `keyboard` | `keyboard` / `handwriting` (`SET-019`) |
| `search_side` | enum | `english` | only written per `SRCH-026` |
| `last_search_query` | string | `""` | per mode (`SET-013`); debounced 750 ms, flushed on stop |
| `camera_auto_save` | bool | `false` | `CAM-080` |

`SET-011` `[MUST]` Script preference is stored **per dictionary mode**, so switching modes restores that
mode's script rather than carrying one over.

`SET-012` `[MUST]` Unknown or corrupt stored values fall back to the default without an error and
without wiping the rest of the store.

`SET-013` `[MUST]` `last_search_query` is stored per dictionary mode so switching modes restores that
mode's last query.

`SET-014` `[MUST]` Not persisted across launches: the entry-detail stack, OCR destination state,
reading draft, voice transcript, script-conversion view state (`TXT-081`…, `CAM-130`…,
`VOICE-096`), HSK level, list and scroll positions (`HSK-016`), the state of the radicals (`RAD-001`), sheet state (word-candidate and handwriting sheets), flash mode,
and whether Settings or the privacy policy was open.

`SET-015` `[MUST]` A settings change that affects widget appearance (dictionary mode, script, tone
colours, theme) triggers a widget refresh (`SET-060`).

`SET-016` `[MUST]` Settings load asynchronously. Until they arrive the app renders defaults; when they
arrive, they apply — **except** that a query the user has already typed is never overwritten
(`SRCH-142`).

`SET-017` `[MUST]` `show_pronunciation` is one global, persisted value (`GLB-120`). The `Show
pronunciation` switch in Settings and the inline toggle buttons (Search, Reading, Voice, entry
header, HSK — `HSK-015`) all read and write this one key; a change from any of them is reflected
immediately in all the others.

`SET-030` `[MUST]` **Only for words I don't know** (on at first) hides the reading of words the user knows (`KNOW-001`) in every passage:
Search sentences, OCR text, Reading, books and Subtitles. Word cards and entries always show theirs. Under it,
**Not for words made of characters from my HSK level** (on at first) also hides the reading of words outside HSK whose
hardest character is within the user's level, unless something else says that they are not known. Tone colours stay on the words that show a
reading, so that an easy word looks like plain text. Hiding all readings keeps both switches as they are.

`SET-047` `[MUST]` **Your HSK level** counts every word up to it as known (`KNOW-004`). It is set in Settings only.

`SET-039` `[MUST]` **Books have their own passage settings.** `Show pronunciation`, its two switches (`SET-030`), `Reading boundaries` and `Tone coloring` are in the
reader's three dots too (`TXT-134`). Each follows the app's setting until it is changed in a book; from then on that one is separate, for
every book, and neither side changes the other (user decision 2026-12-29).

`SET-040` `[MUST]` **Books have a page colour:** `Paper` (the app's own colours), `White`, `Sepia`, `Green` or `Custom` (`SET-045`), chosen from a row of
little book pages, each in its own paper, ink and accent, under the theme in the reader's three dots, for every book (user decision 2026-12-29). Each has a light and a dark version that
follows the theme; `White` is `Black` in the dark. Each has its own accent (red, blue, brown, green, and the hue of the custom page) for the controls, sheets, word sheet and word window
of the open book; tone and HSK colours are adjusted to be legible on it (`GLB-086`). The rest of the app keeps its colours.
A new page colour blends in: the page fades as in `GLB-069`, the colours of the menu blend for as long, and the outline of the chosen little page fades
in while the one before fades out (user decision 2026-12-29); at once with reduced motion.

`SET-045` `[MUST]` **The custom page colour** opens a sheet every time it is tapped, with the colour as it was last chosen (user decision
2026-12-30, in place of `Grey`). Three sliders set it: color, color strength and contrast. That one choice makes both a light and a dark page,
which are shown side by side as they change. The open book and the sheet wear the colour while it is being set, and no veil lies over the page
meanwhile, so that it is seen as it will be (user decision 2026-12-30). The book keeps it with `Use this color`; when the sheet is closed otherwise the old colour comes back. Both pages, their
accent and all text on them meet `GLB-086` wherever the sliders stand.

`SET-046` `[MUST]` **Practice results** stay on the device: the last verdict on each syllable and the last eight on each sound and tone (`q`, `ü`,
3rd tone). A sound or tone is something to keep working on once its last three to eight were doubtful on average: at a chance of a mistake
(`VOICE-104`) of 16% or more for a tone and 8% for a consonant or vowel. No recording and no text of a reading is kept.

`SET-031` `[MUST]` The reader has its own text size, set from its three dots with one letter per step and the chosen one filled in, on top of `text_size`.

`SET-032` `[MUST]` One voice for Chinese and one for English. They are listed by name, never by gender,
and a tap chooses one and plays a sample. Chinese: Mei, Wei, Hao; English: Amelia, Oscar. The first of each is the default
(user decision 2026-12-28).

`SET-033` `[MUST]` `book_speed` is one setting for everything read aloud but the recorded words, in percent of the app's normal speed: `0.7×`…`2.0×` in
steps of 0.1. It can also be changed in a book and beside play in OCR. Normal is
0.7 of NeuTTS's own pace (0.85 of a system voice's), about four characters a second, because the
voices' own pace is too fast for somebody following the characters.

`SET-034` `[MUST]` The app asks once where books are kept (`TXT-125`).

`SET-035` `[MUST]` `Pause between sentences` is a slider from `Short`, the voice's own pauses, to 10 seconds in half seconds.
`Match sentence length` makes the pause as long as each sentence; the slider then has no effect and is dimmed (`MED-109`).

`SET-036` `[MUST]` **Downloaded models.** The section before `About & Attribution` lists, in one card,
`Natural voices` (`MED-100`) and `Speech recognition` (`VOICE-020`), on iOS the
latter once each for Mandarin, Cantonese and English. A row says whether the model is on the device, with the size of a missing one
where the platform reports it, and has one button at most: `Download`, `Retry`, `Download now` while Play waits for Wi-Fi, or
`Delete`. A running download shows its progress and no button. Only a model downloaded for this app can be deleted, after
a question; one inside the app (direct APK) says `Included in the app`, and the system's own on iOS say `Downloaded, managed by
the system`, since other apps may use them too. Opening Settings only reads the state and downloads nothing.

`SET-038` `[MUST]` **Downloaded dictionaries (Web).** The same card as `SET-036` lists `Mandarin`, `Cantonese` and `English`, for the
browser's storage (`ARCH-145`). Mandarin and Cantonese are the mode's dataset with its language model, sentences, grammar and character
parts; English is the English pack. A row says `Downloaded`, `Not downloaded` or, when the dataset is stored and other files are not,
`Partly downloaded`, with the size still to download, and has the button `Download` or `Retry`. A download shows its progress, runs while
the app is used and continues where it stopped after an interruption. Nothing is deleted here. Where the browser gives the tab no storage, the row
says so and has no button. Opening Settings only reads the state and downloads nothing.

`SET-018` `[MUST]` `ui_language` selects the UI language (`GLB-100`, `GLB-102`). `System` follows the
device locale through the mapping and fallback of `GLB-101`; an explicit choice overrides it. Option
labels are shown in their own language whatever the current UI language. Where the platform offers a
per-app language (Android 13+, iOS), the setting uses that mechanism so the system's per-app
language screen and this control stay in agreement. The UI language is independent of dictionary
mode, script and content; changing it keeps navigation and screen state (`GLB-050`).

`SET-019` `[MUST]` `input_method` records the last input method chosen with the input-method button
(`HW-001`…) for the Search and Reading fields. It has no Settings control.

`SET-023` Retired. Ignore any stored `stroke_part_colors` value. Stroke order and practice
always use ink. The DICT explorer assigns component colours independently of tone colours.

`SET-024` `[MUST]` `stroke_speed` (`slow` / `normal` / `fast`, default `normal`) sets how fast the
STROKES tab writes. Normal is `MED-063`'s timing; Slow doubles and Fast halves both each stroke's
duration (its shortest and longest bounds included) and the pause between strokes. A new speed
starts the character being written again at that speed.

`SET-025` `[MUST]` The *Characters and tones* group opens with a preview card that writes 山明水秀 one
character at a time, over and over: a 112 dp stroke canvas beside the idiom (the character being
written underlined), its reading (`shān míng shuǐ xiù`, or `saan1 ming4 seoi2 sau3` in Cantonese
mode), a short gloss and a `Replay` button. It follows the tone and speed controls as they change. The idiom has the four Mandarin tones in order, so tone colours show the whole palette.

`SET-037` `[MUST]` *Sentences and texts* opens with an example sentence, 我经常去公园，感受古老建筑的宁静氛围。 (in Cantonese mode with 嘅),
in the script of the mode (user decision 2026-12-27). It is a passage like any other: it shows at once what `Show pronunciation`, the
HSK level, `Reading boundaries` and tone coloring do, and a tap on a word opens its sheet. It has a word of every HSK level, so that
each step of the level control hides one more reading. The level control unfolds and folds away with `Show pronunciation`.

`SET-027` `[MUST]` `text_size` multiplies the device's text size by 1, 1.15, 1.3, 1.6 or 2 everywhere in the app. The
product stops at 200%, unless the device's own size is larger, which is then kept. The control is one letter per step
(`A`, or `字` in a Chinese interface), drawn small to large at sizes that do not change with the choice, with the chosen
step's name and percentage under it. The change fades in like a theme (`GLB-069`). Home-screen widgets follow the device only.

`SET-026` `[MUST]` On Android and iOS a widget card heads Settings; Web has none (`SET-068`).
- No widget placed: the small Tone colours widget with today's word, exactly as a new widget would
  show it (`SET-063`, HSK 1–3), on a miniature home screen, a heading, one line and one button:
  `Add widget` on Android where the launcher can pin widgets (`requestPinAppWidget`), else `Show me
  how`, which opens three steps for adding it by hand. There is no dismiss button. Some launchers
  accept a pin request and show nothing (a vivo with its shortcut permission off), so once `Add
  widget` or `Add another` has been tapped, `Nothing opened? Show me how` stays under the card.
- After 5 visits to Settings without a widget, or when a widget was placed before and removed, the
  card is a one-line row, `Add today's word to your home screen ›`.
- Widgets placed: a row with their number only (`2 widgets on your home screen`) and `Add another`.
  Android counts both picker styles; iOS counts every size and Lock Screen widget through WidgetKit,
  not the shortcut widgets.

---

### 3. Theme

`SET-020` `[MUST]` `Light` / `Dark` / `Auto` (follow system). The resolved theme drives the palette
(`GLB-060`) and the system bar icon contrast (`GLB-070`).

`SET-021` `[MUST]` The theme applies to the widget as well (`SET-062`).

`SET-022` `[SHOULD]` The design is a fixed brand palette; platform dynamic colour is deliberately not
adopted. The exceptions are the Android widgets' `Wallpaper colours` style (`SET-069`) and shortcut tiles (`SET-070`).

---

### 4. Attribution

`SET-040` `[MUST]` Each bundled data source and model is credited with: name, the role it plays in the
app, its licence, and one or more outbound links. The credits shown here and in `SET-043` are
generated at build time from **one machine-readable attribution source in the repository** — the
same source the CI licence check uses (release practice, [08 — Engineering](08-engineering.md)) —
never maintained by hand in UI code. Platform-specific items are shown only on the platforms that
ship them.

Data sources:

| Source | Role | Licence |
|--------|------|---------|
| CC-CEDICT (via MDBG) | Mandarin headwords, Pinyin, English definitions, variants, notes | CC BY-SA 4.0 |
| CC-Canto / Cantonese dictionary data | Cantonese readings and definitions | CC BY-SA 3.0 (verify at build time) |
| FrequencyWords (zh_cn, OpenSubtitles 2018 via OPUS) | word frequency for ranking and segmentation | CC BY-SA 4.0 |
| HSK syllabus vocabulary parser ([`Punpuf/hsk-syllabus-vocabulary-parser`](https://github.com/Punpuf/hsk-syllabus-vocabulary-parser), pinned version, `PROD-095`): its outputs from the HSK 3.0, 2026 update syllabus (CTI) — word list with CC-CEDICT links, character lists (`HSK-003`, `HSK-098`) — and its patch entries (`cedict_patch.u8`, labelled "HSK parser patch") for the few HSK words CC-CEDICT lacks (`HSK-051`) | HSK word levels, part-of-speech tags, word-to-entry links, character levels; definitions of the patch entries | parser code MIT; CC-CEDICT-derived data and patch entries CC BY-SA 4.0; syllabus facts only, official PDF not redistributed |
| Unicode Unihan database | fallback definitions and readings for characters with no CC-CEDICT or CC-Canto entry (`ENT-126`, `DATA-190`) | Unicode-3.0 (licence notice reproduced in full on the card) |
| Unicode Character Database (`EquivalentUnifiedIdeograph.txt`, `CJKRadicals.txt`) | mapping radical forms to unified ideographs in character decomposition (`ENT-120`…, `DATA-191`) | Unicode-3.0 (same notice) |
| BabelStone IDS (`IDS.TXT`, Andrew West; file date pinned) | character decomposition (`ENT-120`…, `DATA-191`) | free use for personal or commercial purposes; no attribution required, credited anyway |
| Tatoeba / Tatoeba Challenge | Mandarin–English example sentence pairs | CC BY 2.0 FR |
| Tatoeba Cantonese (`yue`) sentences, with English translations via Tatoeba links | Cantonese example sentences (`MED-048`, `DATA-188`); Cantonese frequency corpus (`DATA-189`) | CC BY 2.0 FR |
| OpenCC data (dictionaries, pinned release) | simplified/traditional conversion: examples at build time; script conversion of Reading passages, OCR text and the Voice transcript at runtime (`TXT-081`…, `CAM-130`…, `VOICE-096`, `DATA-195`) | Apache-2.0 |
| Chinese Wikisource (落花生, 一件小事, 呼蘭河傳) | the books every library starts with (`TXT-126`) | public domain; Wikisource edition CC BY-SA 4.0 |
| audio-cmn (Shtooka-derived) | recorded syllable and word pronunciations | CC BY-SA |
| hanzi-writer-data (Make Me a Hanzi derived) | stroke outlines, order, medians | MIT / Arphic Public License |
| Make Me a Hanzi `dictionary.txt` (`decomposition` field) | alternative sequences where BabelStone's has an unencoded part (`DATA-191`) | LGPL-3.0 |
| libime language model (`lm_sc.arpa`, fcitx) | Mandarin word bigrams for multi-word combinations (`SRCH-060`…) | LGPL-2.1-or-later |
| rime-cantonese `essay-cantonese.txt` | Cantonese frequency table (unigram base) and language model (`DATA-189`, `PIPE-077`) | CC BY 4.0 |
| HKCanCor | Cantonese frequency counts and bigrams (`DATA-189`, `PIPE-077`) | CC BY 4.0 |
| Common Voice Cantonese (`yue`) sentences | Cantonese frequency counts and bigrams (`DATA-189`, `PIPE-077`) | CC0 |
| UD_Cantonese-HK | Cantonese frequency counts and bigrams (`DATA-189`, `PIPE-077`) | CC BY-SA 4.0 |
| Cantonese Wikipedia (zh-yue) | Cantonese frequency counts and bigrams (`DATA-189`, `PIPE-077`) | CC BY-SA 4.0 |
| CJK fallback font (OFL-licensed; exact font recorded in the attribution source; mobile only) | glyphs for rare characters missing from system fonts; text is tagged zh-Hans / zh-Hant / zh-HK (`PERF-070`) | SIL OFL 1.1 |
| Noto CJK subsets (Web only; fetched when needed by Compose Multiplatform's web font fallback, not bundled, `ARCH-005`) | Chinese glyphs on Web | SIL OFL 1.1 |

Models, recognition and conversion engines (mobile only unless stated):

| Component | Role | Licence |
|-----------|------|---------|
| sherpa-onnx | voice recognition runtime of the Android app (`VOICE-001`…); not listed on iOS or Web | Apache-2.0 |
| onnxruntime | text recognition on Android and iOS (ONNX Runtime Web on Web); on Android one shared runtime also runs sherpa-onnx | MIT |
| ONNX Runtime QNN plugin and Qualcomm AI Runtime (`ARCH-201`) | text detection on the NPU or GPU of Qualcomm phones, in add-ons of the Play bundle only; the add-on carries Qualcomm's `NOTICE.txt` | MIT; Qualcomm AI Stack License |
| Streaming Paraformer bilingual model (Mandarin / English), [`csukuangfj/sherpa-onnx-streaming-paraformer-bilingual-zh-en`](https://huggingface.co/csukuangfj/sherpa-onnx-streaming-paraformer-bilingual-zh-en) | Android voice recognition model; the only separately downloaded asset on Android: an on-demand Play asset pack in the Play build, packaged in the direct APK (`VOICE-095`); not listed on iOS or Web | Apache-2.0 |
| PP-OCR (PaddleOCR) models: PP-OCRv4 text detector, PP-OCRv6 recogniser, text-line orientation classifier (ONNX files from RapidOCR) | OCR destination on every platform (`CAM-006`…, `CAM-130`…, `ARCH-197`, `DATA-196`) | Apache-2.0 |
| OpenCC KMP library (`opencc-kmp`, project-maintained, pinned version, `ARCH-196`) | runtime simplified/traditional conversion engine; all platforms | Apache-2.0 |
| XLS-R 300M, a speech model by Meta, which the networks of the pronunciation scorer learned from | pronunciation practice, Android and iOS (`ARCH-215`) | Apache-2.0 |
| Word choice model (`DATA-157`), trained for this project with MacBERT as the teacher | chooses the entry and reading of a word from its sentence, every platform | text from Wikimedia projects (CC BY-SA) and Project Gutenberg, chats under Apache-2.0; MacBERT Apache-2.0 |
| NeuTTS Mini 1 and its engine | voices that read books aloud, Android and iOS (`ARCH-210`) | NeuTTS Open License 1.1 (© Neuphonic Limited); licence text ships with the voices |
| ML Kit Digital Ink Recognition model (Chinese), taken from ML Kit's own download and run with ONNX Runtime (Android) or LiteRT (iOS, Web), not through the ML Kit SDK | handwriting recognition (`HW-001`…) on every platform | Google ML Kit terms |

`SET-041` `[MUST]` The app's own code is licensed **Apache-2.0**, so others can build on it
easily. Datasets and models are **separate files under their own licences**, never relicensed: the
CC BY-SA 4.0 dictionaries and the dictionary dataset derived from them (which stays CC BY-SA); the
LGPL-2.1+ Mandarin language-model table, shipped as a separate, replaceable file with its licence
notice and source availability; the Arphic Public License stroke data; the CC BY-SA Cantonese
tables; the CC BY-SA 4.0 HSK parser data and patch entries; the LGPL-3.0 Make Me a Hanzi
alternative sequences; the Unicode-3.0 Unihan/UCD data; and the
BabelStone IDS decomposition file. CC BY and CC BY-SA sources require attribution (`SET-040`). *(Decided: `Q-100`.)*

`SET-042` `[MUST]` Each source's exact version/commit/build date is recorded in the dataset metadata
(`sources`, `DATA-002`) and surfaced in its attribution card, so a user can tell which build of
CC-CEDICT they have. The dataset version shown in `SET-004` is derived from the same record plus the
pipeline commit (`PIPE-166`).

`SET-043` `[MUST]` A separate dialog lists direct runtime library dependencies with version, role,
licence and URL, generated from the same attribution source as `SET-040`.

`SET-044` `[MUST]` Links open in the platform browser.

---

### 5. Launcher shortcuts / quick actions

`SET-050` `[MUST]` Static shortcuts:
- `Read clipboard` (阅读剪贴板) — opens the Reading destination and pastes (`TXT-057`);
- `Scan Chinese` (扫描中文) — opens the OCR destination with its live camera feed (`CAM-006`);
- `[SHOULD]` `Listen and transcribe` (听写语音) — opens the Subtitles destination (`VOICE-001`…); Android and iOS;
- `Random word` (随机词语) — opens a random entry of the whole dictionary (`SET-071`); Android and iOS.

Each shortcut has its title only, the same on Android and iOS: no subtitle on iOS, and on Android
the long label is the title. The matching widgets (`SET-070`) take the same title, with no description.

`SET-051` `[MUST]` The clipboard shortcut must defer its clipboard read until the window actually has
focus (`TXT-053`), so it works when launched cold.

`SET-052` `[MUST]` A shortcut's action is **consumed** on handling (the intent action is reset) so
activity recreation, rotation, or a later Back does not re-trigger it.

`SET-053` `[MUST]` On Android these are static launcher shortcuts and on iOS Home Screen quick
actions, the Voice one included on both (optional per `SET-050`). On Web they are omitted, or — if a
PWA manifest is shipped — `Read clipboard` and `Open camera` are exposed as PWA shortcuts; Web has no
Voice destination, so no Voice shortcut.

---

### 6. Share targets

On **Android only**, the app receives shared **images** (→ OCR destination) and shared **text**
(→ Reading destination). iOS has no share target in v1 (no share extension), and Web registers none.

`SET-054` `[MUST]` On Android the app registers as a share target for `image/*` (`ACTION_SEND`).
Receiving a shared image opens the OCR destination
(`CAM-002`, `CAM-006`) in gallery-review mode and runs OCR on it (`CAM-040`).

`SET-055` `[MUST]` On Android a shared item (image URI or text) is read once; the intent is
consumed so activity recreation, rotation or a later Back does not re-deliver it. Only
an image URI's scheme and authority may be logged; shared text is never logged.

`SET-056` `[MUST]` On Android the app is a share target for **text**: an `ACTION_SEND` filter for
`text/plain`, and an `ACTION_PROCESS_TEXT` activity labelled `Look up in Shenzhen Dictionary` in the
system text-selection menu (read-only: the app never returns replacement text). Received text is handled per `TXT-080`: the Reading destination opens,
**replaces its current draft** with the text and analyses it (`TXT-051`; long text is chunked per
`TXT-015`). Blank text is ignored: Reading opens with its draft unchanged. Consumed once per
`SET-055`.

---

### 7. Home-screen widget (HSK word of the day)

`SET-060` `[MUST]` A home-screen widget on Android and iOS shows one HSK word per day, or more
often (`SET-061`). Responsive
across four sizes — Android about 110x120 (two launcher cells wide), 180x120, 250x150, 320x210 dp; iOS small, medium, large — showing
progressively more content (headword and reading, then definitions, then more definitions/notes). On
iOS two Lock Screen-only widgets (iPhone, and iPad in both orientations) show the same word: `HSK
word · Stacked`, a large headword and reading on their own line with the definition below, all
centred horizontally and vertically (accessory rectangular), also offered as the headword and reading on one line above the clock
(accessory inline); and `HSK word · Big characters`, the headword as a fixed-size block on the left (one
large character, two side by side, three or four in a 2×2 grid) with the reading and definition
beside it (accessory rectangular). Neither has a background box; both use the system's Lock Screen
tint, not the app's theme or tone colours. Besides the HSK levels, each Lock Screen widget's Edit
Widget sheet has `Show pronunciation` (on by default), which hides the pinyin or Jyutping.

`SET-061` `[MUST]` Each widget **instance** has its own persisted level mask (a 7-bit set of HSK
levels) and **update interval**, chosen in a configuration activity when the widget is placed
(Android) or in the widget's Edit Widget sheet (iOS); on both a new widget starts with HSK 1, 2 and 3. The
interval is one of `Every hour`, `Every 2 hours`, `Every 3 hours`, `Every 4 hours`, `Every 6 hours`,
`Every 8 hours`, `Every 12 hours` or `Every day` (the default); each divides a day, so the word
changes on the hour, counted from local midnight. With no levels selected the widget shows
`Choose HSK levels`.

`SET-062` `[MUST]` The widget follows the app's dictionary mode (Jyutping and Cantonese-first
definitions in Cantonese mode, `HSK-092`, `HSK-096`), script, tone-colour and theme settings, and
refreshes when any of them changes. The global `show_pronunciation` (`SET-017`) does not apply to
widgets; instead each widget instance has its own `Show pronunciation` switch (on by default), in its
configuration activity (Android) or Edit Widget sheet (iOS), which hides the pinyin or Jyutping.
*(Decided: `Q-114`.)*

The definition is shown as **numbered meanings**: the projection's senses (`DATA-130`) when the
entry has two or more; a single sense is split into its glosses on `;` outside brackets instead. When
every meaning fits, they are a list, one per line, the numbers right-aligned in a column as wide as
the widest and wrapped lines indented under the meaning. Otherwise they run on one after another
(`1. idea  2. opinion  3. meaning`): all of them when they fit that way, else as many whole meanings
as fit, followed by `+N more` in the muted colour for the rest. On iOS, when that would leave a line
or more empty, the running text fills the space instead and ends in `…`. The badges sit at the
bottom of the widget. At the smallest size (Android compact, below 200 × 130 dp; iOS small) the
definition comes before the level badges: they are shown when every meaning fits with them, and left
out, giving their room to the meanings, when not. Larger sizes (Android medium and large, iOS medium
and large) always show the badges, the meanings fitting the space above them. The numbers read `1.` in bold, in the text's own colour, as the app
numbers senses; a single meaning has no number. A meaning's sense tags (`ENT-058`, from the
projection's `tags`, `DATA-130`) lead it after its number, in the interface language, as on cards:
small bold capitals in the muted colour at about 72 % size, like the app's section labels, with no box
(a widget's text cannot draw the cards' outline inline, and a tinted box does not sit evenly on the line); a single sense split into glosses carries its tags on the first. The fit is measured against the widget's size
(Android: 16 responsive sizes, the launcher showing the largest that fits and stretching it to the
widget, the text measured as a TextView lays it out. Two cells wide has five heights, 110 to 230 dp,
as tall narrow widgets lose most to the steps; 180 and 220 dp wide have three, 110 to 190; 270 dp has
190; 320 dp has four, 110 to 250. The layout shown is stretched to the widget, whose width lies
between the size's width and the next one's, so the text is measured at the middle of that range, or
at the launcher's reported width when wider and still in range (a vivo 2×3 is about 153 dp wide on
the 110 dp layout and reports 128 dp: measured at 110 dp, its meanings stopped half way down). A
guess too wide costs only the last line, which ends in an ellipsis. The height is measured at the
launcher's reported portrait height while that lies between the size's height and the next taller
one's at its width, or above the tallest (a vivo 3×3 is about 247 dp tall on the 220 × 190 layout),
else at the size's own. iOS: a layout that measures each form against the space). The headword grows with the widget (Android
21 / 24 / 29 / 34 sp for narrow (below 160 dp wide), compact, medium and large; iOS 24 / 29 / 36 pt for
small, medium and large). No size leaves out the definition. The Android widget can be as narrow as two
launcher cells (`minWidth` and `minResizeWidth` 110 dp); it is placed three cells wide by default where
the launcher honours `targetCellWidth`.

On iOS the home screen widget carries the headword's first character huge and faint behind the text,
running off the bottom-right corner: the accent at about 6 % opacity (10 % in dark) in full colour,
a white etching at about 5 % when the system renders the widget tinted or clear. On the small widget
it stays in the bottom-right corner (100 pt, about a quarter of the card) rather than filling it; the
narrow Android size does the same.

`SET-063` `[MUST]` The word is derived **deterministically** from the device-local time slot and
the level mask, and **no word repeats until every candidate has been shown**:

1. **Candidates:** the words in the selected levels (every row is linked, `HSK-050`), de-duplicated
   by entry id, sorted by entry id; `n` is their count.
2. **Slot:** `slot = floor((epochDay × 24 + hour) / interval)`, where `epochDay` is the signed
   day count since 1970-01-01 of the local date, `hour` the local hour (0–23) and `interval` the
   widget's update interval in hours (`SET-061`). For a daily widget the slot is the epoch day.
3. **Cycle and position:** `cycle = floor(slot / n)`, `position = slot mod n` (floor division and a
   non-negative modulo, so negative slots work).
4. **Deck:** the cycle's order is a Fisher–Yates shuffle of `0 … n−1`: for `i` from `n−1` down to 1,
   swap places `i` and `j = r_k mod (i + 1)`, where `r_k = splitmix64(seed + k × 0x9E3779B97F4A7C15)`
   is the k-th draw (k = 0, 1, …) and
   `seed = cycle XOR (levelMask << 32) XOR (interval << 40)`.
5. **Pick:** the candidate at `deck[position]`. Where a cycle's deck starts with the word the
   previous cycle's deck ended on, its first two places are swapped, so no word shows twice in a
   row across cycles. With `n = 1` the one word always shows; with `n = 2` the words alternate
   (`slot mod 2`).

6. **Variant:** a widget reads the deck at its **variant** `v` (0 for the in-app Word of the Day):
   `position = (slot mod n + offset(v)) mod n` in the same cycle's deck, where `offset(v)` is
   `floor(n × b(v))` and `b(v)` is the base-2 van der Corput sequence (`b(0..7)` = 0, ½, ¼, ¾, ⅛, ⅝,
   ⅜, ⅞: `v`'s binary digits mirrored after the point). Widgets of the same levels and interval with
   different variants therefore never show the same word at once (while `n` allows), each still
   shows every word once per cycle, and adding a variant never moves the others. With `n = 2` the
   variant shifts the alternation by `offset(v)`.
   - **Android:** a widget gets its variant at configuration: the one it has, if no other placed,
     configured widget with the same levels and interval uses it, else the lowest such variant free.
     Widgets are told apart by their system widget id; a widget keeps its variant when others are
     added or removed. The configuration preview shows the word at the variant the widget would get.
   - **iOS:** WidgetKit gives a widget nothing that tells it apart from an identical one, so each
     widget's Edit Widget sheet has `Word` (`Word 1`…`Word 4`, default `Word 1`), and each size and
     Lock Screen widget has its own four variants: `v = (word − 1) + 4 × place`, where `place` is 0
     small, 1 medium, 2 large, 3 Lock Screen stacked, 4 inline, 5 big characters. So widgets of
     different sizes differ on their own, and two of one size differ once one is set to `Word 2`.

So each word shows exactly once per cycle of `n` slots, in an order that changes every cycle, and
nothing is stored but a widget's variant: the slot and variant alone decide the word. All arithmetic is on unsigned 64-bit integers
with wrap-around; `epochDay`, `slot` and `cycle` are signed 64-bit, converted to unsigned by two's
complement; `>>` is a logical shift; every modulo is taken on the unsigned result. `splitmix64` is
exactly:

```
z = x + 0x9E3779B97F4A7C15
z = (z XOR (z >> 30)) * 0xBF58476D1CE4E5B9
z = (z XOR (z >> 27)) * 0x94D049BB133111EB
return z XOR (z >> 31)
```

Every platform, including Web, uses this function (one shared Kotlin implementation, or `BigInt` in
any JavaScript path) so the same slot, mask and interval always produce the same word. Test
vectors: `splitmix64(0)` = `0xE220A8397B1DCDAF`; seed for cycle 20736, mask `0x7F`, interval 24 =
`0x0000187F00005100`; seed for cycle −1, mask `0x01`, interval 24 = `0xFFFFE7FEFFFFFFFF`; the deck
of cycle 0, mask `0x7F`, interval 24, `n = 10` is `7 9 8 3 6 4 5 1 0 2`; slot 20736, mask `0x7F`,
`n = 11000`, daily → index 5411; local 2026-10-10 13:00 hourly → slot 497677, and with mask `0x07`
and `n = 1010` → index 202. Changing the mask or the interval must change the order. The pick is
stable within one dataset version; a new dataset version may change `n` and so the order. The same
function and candidate rule, with the daily interval, drive the in-app Word of the Day card
(`SRCH-115`), so a daily widget and the card with the same mask show the same word on the same day.

`SET-064` `[MUST]` Tapping the widget opens **that exact entry's** detail in the app via the entry
route of the widget's dictionary mode — `/zh/word/{natural-key}` or `/yue/word/{natural-key}`
(`GLB-110`) — carrying the entry's natural key (`DATA-014`, `DATA-212`),
never its `entry_id`. The app switches to Search, clears any existing detail stack, and pushes that
entry; if the dataset is still opening it waits and then opens it. The link's mode applies to that
route — and routes pushed from it — only (`GLB-110`): it does **not** change the persisted
`dictionary_mode`, and leaving the stack returns to the user's own mode.

`SET-065` `[MUST]` The widget has a speaker button that plays the word's pronunciation from the audio
installed with the app (on mobile all audio is installed up front, `MED-010`) **without opening the
dictionary database**. On iOS a Lock Screen tap that asks for Face ID runs at the moment of the
unlock, when the system may still refuse to start audio: switching the audio session on is retried
for up to 2 s, and a clip that did not start is tried once more. Every tap ends (a tap that never
ends makes the system ignore the next ones): at once when the session never comes on, and the
system voice within 6 s, after which it is replaced. The app keeps a short trace of the last taps
on the device (`Documents/widget-audio.log`, 400 lines, never sent anywhere).

`SET-066` `[MUST]` The widget reads a small dedicated projection asset (`DATA-130`) — entry id, natural
key, levels, both scripts, readings, header notes, definitions, notes — never the full dictionary. It
must render with a bounded, small memory and time cost inside the widget host's limits.

`SET-067` `[MUST]` The widget refreshes at the start of each of its slots (`SET-063`), and on date
change, time set and timezone change. Android schedules one inexact alarm, a few seconds after the
next slot of the shortest interval among the placed widgets, addressed to the Big character receiver
(a receiver the manifest declares, enabled whichever styles are placed). The system's own widget
update runs every 30 minutes (`updatePeriodMillis`, the shortest Android allows), redraws and
re-arms the alarm. It is the one trigger that reaches an app some systems have frozen: a vivo on
Android 16 deletes a frozen app's alarms and holds its jobs, so there the word changes within
about 50 minutes of the slot starting. iOS lays out one timeline entry per slot for the coming seven days,
so the word still changes on time when WidgetKit defers its reload. On Android a refresh (the alarm, the system's own update, a settings save)
draws every placed widget and hands it to the launcher within the same broadcast, finding the widgets
through the system's widget list, since some systems pause a background app within a second or two;
each widget keeps the word it picked for its current slot, so a redraw within the slot shows it
without reading the projection, and a widget never shows `Loading` over a word it already had.

`SET-068` `[MUST]` Android ships a Glance widget, iOS a WidgetKit extension. The daily pick
(`SET-063`) and the projection reader (`DATA-130`) live in shared, platform-neutral Kotlin code; the
iOS extension does not link the shared framework, so it carries a Swift port of exactly those two
(checked against the `SET-063` vectors) and receives everything settings-dependent — mode, script,
tone colours, theme, palettes, interface strings — from the app through the App Group
`group.com.szdict.app`. The speaker button is an audio-playback intent the app's process performs.
Web has no equivalent. *(Decided: `Q-071`.)*

`SET-069` `[MUST]` On Android each widget **style** is its own entry in the widget picker, with its
own name, description and preview: a layout that shows a sample word (小学生 xiǎo xué shēng, whose
three syllables carry three different tones, with three numbered meanings, HSK 1) in that style's
colours (`Wallpaper colours` in its dark theme), and a rendered image of it for launchers before
Android 12. The style is fixed by the entry;
the configuration activity (`SET-061`) has no style choice and starts a new widget at HSK 1–3. There
are two styles, listed in this order:

- `Tone colours` (`HSK word · Tone colours`): the app's palette with a thin border, the same large corners as `Wallpaper colours`
  (24 dp), outlined play button and level badges in each level's colour, and tone colours as set.
  The headword's first character is drawn huge and faint (the accent colour at about 8 % opacity,
  13 % in dark) behind the text, running off the bottom-right corner.
- `Wallpaper colours` (`HSK word · Wallpaper colours`), Material You: no border, 24 dp corners, and colours from the system's wallpaper palette
  (Android 12 and later; the app's palette before), resolved by the launcher so they follow a
  wallpaper change. The play button and level badges are filled tonal chips. The app's theme setting
  still picks light or dark; tone colours are not applied, since they would clash with the
  wallpaper colours. The headword's first character sits behind the text as in `Tone colours`, in
  the colour one tone off the card at about 60 % opacity.

`SET-070` `[MUST]` The launcher shortcuts (`SET-050`…`053`: read the clipboard, scan with the camera,
voice, random word) are also offered as one-tap widgets, one per action, each doing what its shortcut does. On
Android each is a 1 × 1 Material You tile (the card colour from the wallpaper, following light and
dark) with the shortcut's icon in a filled tonal circle; its layout is also its picker preview. On iOS
each is a small Home Screen widget (the icon in a tinted circle of the app's accent, with the action's
name), a Lock Screen circular widget, and a Control Center control; they open
`szdict://shortcut/<action>`, which the app runs as the quick action of the same name.

`SET-071` `[MUST]` `Random word` (shortcut `SET-050`, widget `SET-070`) switches to Search, clears the
detail stack and opens an entry drawn uniformly at random from **every** entry of the current
dictionary mode, not only HSK words, a new one on every use; the persisted mode is unchanged. The
icon is a die.

---

### 8. Edge cases (all `[MUST]`)

`SET-080` Switching dictionary mode while a detail stack is open clears it and re-runs the search
(`PROD-043`).

`SET-081` Switching script while a detail stack is open keeps the stack and refreshes every route in
place (`ENT-092`, `GLB-030`).

`SET-082` A widget whose selected levels are all removed from a new dataset shows `Word unavailable`
rather than an empty card.

`SET-083` A widget tap whose natural key no longer resolves in the current dataset opens the app and
shows the entry error state.

`SET-084` The auto-save switch is absent on Web.

---

### 9. Privacy policy

`SET-090` `[MUST]` The app has **one privacy policy**, served at the route `/privacy` (`GLB-110`)
in the app and at `szdict.com/privacy` on the website — same route, same content. The app **bundles**
the policy text, so it works offline, in **English, Simplified Chinese and Traditional Chinese**,
shown in the UI language (`GLB-101` fallback); the website serves the same text from the same source
file, published with each web deploy (release practice, [08 — Engineering](08-engineering.md)). It is
reached from the `Privacy policy` row in Settings (`SET-002`) and the `Privacy policy` link in the
About & Attribution block (`SET-004`); it opens as a pushed route over Settings with a back/up control
(like `SET-005`) and is a single readable-width text page (`GLB-067`). The policy states, at least
(spec summary, not the legal text):
- no accounts and no telemetry or analytics;
- Android makes no network requests of its own; the only downloads are those managed by Google Play or
  the OS;
- what the Web app fetches: szdict.com (app, dataset, OCR model and other assets) and the font host
  (`ARCH-005`);
- what is stored on the device: preferences (`SET-010`), the last search query, and cached datasets
  and models;
- camera and microphone are used only on the device for OCR and Voice, and nothing captured is stored
  except photos the user chooses to save (`CAM-080`);
- shared text and images (share targets, `SET-054`…) are processed on the device only;
- the user's own data (`USER-001`): what it is, that it may be in the device's backup, and how to export and delete it.
