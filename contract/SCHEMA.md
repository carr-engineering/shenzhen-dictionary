# Dataset physical contract (schema_version 3)

Binding boundary between `pipeline/` (writer) and `app/core` (reader). The logical model is
`docs/07-data.md` §2–§8, §12, §15; this file fixes the physical encoding (`DATA-140`… is `[REC]`,
this is what we ship). Where this file and `docs/07-data.md` disagree on *encoding*, this file wins;
on *meaning*, the spec wins. Change both sides in one commit and bump `schema_version`.

## Files (pipeline output directory `pipeline/out/`)

| File | Contents |
|------|----------|
| `mandarin.db`, `cantonese.db` | main dataset, one per mode, identical schema |
| `mandarin-lm.db`, `cantonese-lm.db` | language-model companion (`DATA-151`…`DATA-154`; Mandarin also the combination model, `DATA-156`) |
| `mandarin-widget.json`, `cantonese-widget.json` | widget / Word-of-the-Day projection (`DATA-130`) |
| `fixture/…` | the same files built from the small fixture sources (`ARCH-151`) |
| `packs/sentences.db`, `packs/sentences-yue.db` | example sentences |
| `packs/decomposition.db` | IDS decomposition + Make Me a Hanzi matches + reverse component index (`part_of`) |
| `packs/english.db` | English → Chinese dictionary, shared by both modes |
| `packs/grammar.db` | HSK grammar points and lessons, shared by both modes |
| `packs/audio/…` + `packs/audio/catalog.json` | recorded audio, flat files |
| `build-report.json` | counts, gates, unresolved references |

SQLite: page size 4096, `journal_mode=DELETE`, `VACUUM`+`ANALYZE`, `PRAGMA user_version = schema_version`.
All tables with a natural primary key are `WITHOUT ROWID`.

## Primitive encodings

- **varint**: unsigned LEB128.
- **id list (delta)**: ascending ids, first as varint, then each delta as varint.
- **id list (plain)**: varints in the stored order (used where order is meaningful, not ascending).
- **JSON**: UTF-8, compact, keys exactly as below; absent optional key == null/empty.
- **zjson**: raw DEFLATE (zlib *without* header, wbits −15) of JSON, compressed against the dataset's
  **preset dictionary** when the file has a `body_dict` row (Kotlin: `Inflater(true)` +
  `setDictionary` on JVM/Android; Python: `zlib.decompressobj(-15, zdict)`).
- Matching keys use `SRCH-010` normalisation (NFKC + apostrophe/middle-dot folding), `DATA-071`.

## Main dataset tables

```sql
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;
-- keys: every DATA-002 / DATA-155 field as text; lists/objects as JSON text
-- (sources, asset_packs, decomposition_hashes, lm_source, lm_file). Booleans "0"/"1".
-- has_trigram_model: the companion carries the combination model (note 25).

CREATE TABLE entry(
  id INTEGER PRIMARY KEY,
  trad TEXT NOT NULL, simp TEXT NOT NULL,
  reading_display TEXT,               -- NULL = reading_canonical rendered for the dataset: Jyutping
                                      -- verbatim; Pinyin with tone marks per syllable (GLB-015), a
                                      -- comma attached (note 21). Stored where that differs: capitalised
                                      -- readings, tokens outside the inventory.
  reading_canonical TEXT NOT NULL,    -- 'ni3 hao3'
  reading_source INTEGER NOT NULL,    -- 0 cedict 1 cccanto 2 cccedict_canto 3 hsk_patch 4 unihan 5 none
  syllables TEXT,                     -- toneless, space-joined: 'ni hao'. NULL (with tones) = derived from
  tones BLOB,                         -- reading_canonical: split at spaces, a token's trailing digit is its
                                      -- tone (0 without one), the rest lowercased ('u:' -> 'ü') its syllable.
                                      -- Stored only where that differs (tokens outside the inventory).
  flags INTEGER NOT NULL,             -- bit0 proper noun, bit1 segmentable, bit2 unihan-only,
                                      -- bit3 has CC-Canto (cantonese/cantonese_adapted) block,
                                      -- bits 4-7 primary-reading rank (note 18),
                                      -- bit8 has grammar lessons (packs/grammar.db, word_lesson)
  freq_rank INTEGER NOT NULL,         -- 1 = most common, 1000000 = unranked
  char_count INTEGER NOT NULL,        -- code points of simp
  natural_key BLOB,                   -- NULL = derived (below). 8 bytes: the first 8 bytes of
                                      -- sha256(trad + ' ' + simp + ' ' + R), R = reading_canonical with the
                                      -- source capitalisation kept ('Wang2' vs 'wang2'; see Clarifications).
                                      -- The app's key string is its 16 lowercase hex characters.
  merge_simp INTEGER, merge_trad INTEGER,
  hsk TEXT NOT NULL,                  -- JSON [{"l":1,"pos":["动"],"x":0|1}] main levels (x=0) then
                                      -- extra bracketed levels (x=1), ascending; '' when none
  hsk_via TEXT NOT NULL,              -- same shape, levels via variant (DATA-193); '' when none
  audio_key TEXT,                     -- canonical word audio key or NULL (MED-005)
  ulp INTEGER NOT NULL                -- unigram log-probability of the entry's word x 100 (natural log,
                                      -- note 5); -6000 for a non-segmentable entry
);
CREATE TABLE natural_order(ids BLOB NOT NULL);  -- one row: every entry id, 3 bytes big-endian each, in the
                                      -- order of the natural keys: a key is found by binary search
CREATE TABLE body(block INTEGER PRIMARY KEY, data BLOB NOT NULL);    -- entry bodies, 64 to a block, see below
CREATE TABLE body_dict(id INTEGER PRIMARY KEY, dict BLOB NOT NULL);  -- one row (id 1): the preset DEFLATE
                                      -- dictionary of every body.data; no row = plain DEFLATE

CREATE TABLE headword(key TEXT, entry_id INTEGER, kind INTEGER,   -- kind: 0 exact (simp/trad),
  PRIMARY KEY(key, entry_id, kind)) WITHOUT ROWID;                -- 1 folded, 2 lowercased, 3 radical_form

CREATE TABLE reading(key TEXT, entry_id INTEGER, alt INTEGER,     -- key: space-joined toneless syllables
  alt_note INTEGER, tones BLOB,                                   -- alt: 0 main, 1 also_pr, 2 taiwan_pr
  PRIMARY KEY(key, entry_id, alt, alt_note)) WITHOUT ROWID;       -- alt_note: ordinal into body.alt; tones always set
-- A second form with the syllables joined WITHOUT spaces is NOT stored; the app derives
-- prefix ranges from parsed syllables.

CREATE TABLE char_idx(ch TEXT PRIMARY KEY, postings BLOB) WITHOUT ROWID;     -- id list (plain), (freq_rank,id) order
                                      -- (the app re-ranks a list it shows: SRCH-070 caps freq_rank by HSK level).
                                      -- ch '' lists the entries whose matching key has a character that is no
                                      -- Hanzi. "Containing" searches use this table too (DATA-074).
CREATE TABLE en_token(token TEXT PRIMARY KEY, postings BLOB) WITHOUT ROWID;
-- en_token postings: sorted by (entry_id, sense): repeated [varint entry_id delta (0 allowed for
-- further senses of the same entry), varint (sense_index << 2 | flags)]; flags bit0 CC-Canto, bit1 Unihan.

CREATE TABLE merge_group(id INTEGER PRIMARY KEY, script INTEGER,  -- 0 simplified, 1 traditional
  members BLOB,                                                   -- id list (plain), primary first
  variants TEXT);                                                 -- JSON array of alternate-script forms

CREATE TABLE hsk_row(row_id INTEGER PRIMARY KEY, ord INTEGER, level INTEGER, simp TEXT, trad TEXT,
  homograph INTEGER, pos TEXT,        -- JSON ["动","名"]
  extra_levels TEXT,                  -- JSON [{"l":4,"pos":["副"]}]
  entry_id INTEGER NOT NULL, also_entry_ids TEXT,   -- JSON [int]
  sort_key TEXT);
CREATE INDEX hsk_row_level ON hsk_row(level, ord);  -- ord = storage order of DATA-121 (global, dense)
CREATE TABLE hsk_char(ch TEXT PRIMARY KEY, ord INTEGER, level INTEGER, writing INTEGER,
  writing_band TEXT, entry_id INTEGER, sort_key TEXT) WITHOUT ROWID;
CREATE INDEX hsk_char_level ON hsk_char(level, ord);
CREATE TABLE hsk_pos_label(token TEXT PRIMARY KEY, en TEXT, zh_hans TEXT, zh_hant TEXT) WITHOUT ROWID;
CREATE TABLE label(key TEXT PRIMARY KEY, en TEXT, zh_hans TEXT, zh_hant TEXT) WITHOUT ROWID;

CREATE TABLE syllable(value TEXT PRIMARY KEY, idx INTEGER) WITHOUT ROWID;  -- idx dense from 0
CREATE TABLE syllable_alias(src TEXT PRIMARY KEY, dst TEXT) WITHOUT ROWID;
CREATE TABLE syllable_abbrev(abbrev TEXT, syllable TEXT, PRIMARY KEY(abbrev, syllable)) WITHOUT ROWID;
CREATE TABLE popular(rank INTEGER PRIMARY KEY, entry_id INTEGER);
CREATE TABLE english_word(word TEXT PRIMARY KEY, freq INTEGER) WITHOUT ROWID;  -- note 19 (optional table)
```

**Natural key of a row with `natural_key` NULL:** as above, with R = `reading_canonical`, each
space-separated token's first letter capitalised where the token at the same place of the *stored*
`reading_display` starts with a capital (only when both have as many tokens; `reading_display` NULL:
`reading_canonical` as it is). The column is filled only where that gives another key.

### Entry bodies (`body`)

Entry `id` is line `id % 64` (from 0) of block `id // 64`. `data` is raw DEFLATE against the preset
dictionary, as zjson; the text is one line of compact JSON per id, joined by `\n`, an empty line for an
id without an entry. (Neighbours share most of their text, so blocks are a third smaller than single
bodies; opening one entry inflates about 20 KB.) A line expands to this object:

```jsonc
{
  "senses": [ { "t": "to love", "src": "cedict",        // DATA-020 source enum as string
                "tags": ["idiom"], "tok": ["to","love"], // DATA-077 tokens
                "seg": [SEG, …],
                "evr": true } ],                          // only when the sense carries an embedded_variant_ref
  "blocks": [ { "kind": "mandarin", "label": "block_mandarin", "first": 0, "count": 3,
                "collapsed": false,
                "readings": [ { "d": "xíng", "c": "xing2", "first": 0, "count": 3 } ] } ],
  "notes":  [ { "kind": "classifier", "label": "classifier", "refs": [REF, …],
                "reading": null, "extra": null } ],
  "redirect": { "kind": "variant", "text": "variant of …", "seg": [SEG, …],
                "target": 123, "resolved": true },        // or absent
  "alt": [ { "kind": "taiwan_pr", "d": "xīngqí", "c": "xing1 qi2" } ]   // alternative readings, in note order
}
```

**Omitted defaults (the reader MUST apply them; they cut the body size by about 60 %):**

First, what schema version 3 leaves out (`enc.compact_body` / `enc.expand_compact_body`; `Body.expanded()`):

- block `first` absent ⇒ where the block before it ends (0 for the first), `count` ⇒ the rest of the
  senses, `label` ⇒ `"block_" + kind`, `collapsed` ⇒ `false`; in its `readings`, `d` ⇒ rendered from
  `c`, `first` / `count` ⇒ the block's;
- sense `src` absent inside a block of kind `cantonese` ⇒ `"cccanto"`, `cantonese_adapted` ⇒
  `"cccanto_adapted"`, `hsk_patch` ⇒ `"hsk_patch"`, `unihan` ⇒ `"unihan"`;
- sense `t` / redirect `text` absent ⇒ the segments' text joined (`t`, else `tr`);
- segment `k` absent ⇒ `"t"` when it has only `t`, otherwise `"ref"`; in a reference `si` absent ⇒ `tr`,
  and when it has `c`: `d` absent ⇒ rendered from `c`, `rom` absent ⇒ `"pinyin"`; `""` for either = none;
- note `label` absent ⇒ `kind`, `refs` ⇒ `[]`, `reading` / `extra` ⇒ none; alternative reading `d`
  absent ⇒ rendered from `c`; `senses` absent ⇒ `[]`.

Then, as in version 2:

- sense `src` absent ⇒ `"cedict"`; `tags` absent ⇒ `[]`;
- sense `seg` absent ⇒ `[{"k":"t","t": <the sense's t>}]` (the sense is plain text);
- sense `tok` absent ⇒ the `SRCH-013` tokenisation of the sense's `t` (lowercase, split on
  non-`[a-z0-9]`, plural stem). It is present only when it differs (senses whose text contains
  references or readings, or whose structural tag replaced a source word such as `surname`);
- `blocks` absent ⇒ no block when `senses` is empty, otherwise exactly one block
  `{"kind":"mandarin","label":"block_mandarin","first":0,"count":<n senses>,"collapsed":false,
  "readings":[{"d":<entry.reading_display>,"c":<entry.reading_canonical>,"first":0,"count":<n senses>}]}`;
- `notes` absent ⇒ `[]`; `redirect` absent ⇒ none; `alt` absent ⇒ `[]`.

`readings` is present on `mandarin` and `hsk_patch` blocks only. `t` is the plain display text of the
sense: references are written as their Hanzi only (simplified form in the Mandarin dataset,
traditional in the Cantonese one) and bracketed readings as `[display]`; render from `seg` when present.
`contract/fixture/*.db` contains examples of every shape.

`SEG` is one of
`{"k":"t","t":"text"}`,
`{"k":"r","d":"display","rom":"pinyin"}` (bracketed reading, not a link),
`{"k":"ref","tr":"一點","si":"一点","d":"yī diǎn","c":"yi1 dian3","id":123,"rom":"pinyin"}`
(`d`, `c`, `id` optional). `REF` (in notes) is the `ref` object without `"k"`.

## Language-model companion (`*-lm.db`)

```sql
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;   -- dataset_id, dataset_version, lm_word_count,
                                                                     -- has_trigram_model (when the tables below are present)
CREATE TABLE lm_entry(entry_id INTEGER PRIMARY KEY, lm_word INTEGER, lm_unigram INTEGER); -- unigram = codebook index
CREATE TABLE lm_codebook(kind INTEGER, code INTEGER, value REAL,     -- kind 0 unigram, 1 bigram, 2 backoff;
  PRIMARY KEY(kind, code)) WITHOUT ROWID;                            -- combination model (note 25): 3 bigram2,
                                                                     -- 4 bigram2 backoff, 5 trigram, 6 trigram
                                                                     -- backoff, 7 unigram2; natural-log values
CREATE TABLE abbr_idx(key TEXT PRIMARY KEY, postings BLOB) WITHOUT ROWID;
-- abbr_idx postings, descending unigram: varint count, then per posting:
--   varint entry_id, varint lm_word, byte lm_unigram, byte alt (0/1/2), byte n, n × varint syllable idx
CREATE TABLE bigram(left INTEGER PRIMARY KEY, block BLOB);
-- block: byte backoff code, varint count, count × varint successor lm_word delta (ascending),
--        count × byte bigram code

-- Combination model (DATA-156, note 25), Mandarin only; absent from older files and from Cantonese:
CREATE TABLE unigram2(block INTEGER PRIMARY KEY, codes BLOB);
-- block = lm_word >> 8; codes = 256 bytes (the last block shorter), one kind-7 code per word
CREATE TABLE bigram2(left INTEGER PRIMARY KEY, block BLOB);
CREATE TABLE word_choice(name TEXT PRIMARY KEY, data BLOB NOT NULL) WITHOUT ROWID;  -- Mandarin: 'model', 'forms' (note 26)
-- block: the layout of `bigram` with codebooks 3 (values) and 4 (backoff)
CREATE TABLE trigram(key INTEGER PRIMARY KEY, block BLOB);
-- key = (w1 << 17) | w2 of the page's first context. block: the contexts of w1 in ascending w2, each:
--   varint (w2 - previous w2 of the page; 0 for the first), byte backoff code (kind 6), varint count,
--   count × varint successor w3 (first absolute, then deltas, ascending), count × byte value code (kind 5).
-- A new page starts when w1 changes or the page has reached 3,900 bytes. The row of context (w1, w2)
-- is the one with the greatest key <= (w1 << 17) | w2 and >= w1 << 17.
```

## Widget projection (`*-widget.json`)

```jsonc
{ "dataset_version": "…",
  "labels": { "pos_verb": { "en": "Verb", "zh_hans": "动词", "zh_hant": "動詞" } },
  "rows": [ { "id": 1, "key": "natural_key", "levels": [1],
    "simp": "爱", "trad": "愛", "reading": "ài", "senses": ["to love", "affection"],
    "tags": [["pos_verb"], []] } ] }
```
Rows are in `hsk_row.ord` order, one per HSK row (`DATA-130`). `senses` holds one text per sense of the
entry, in order, as many as fit a 240-character `; `-joined summary (a first sense longer than that is
cut with `…`); a sense may itself contain `;`. A redirect gives its own text and then its resolved
target's senses (200 characters); an entry with only notes, one text of its notes. Readers also accept
the earlier single `gloss` string, read as one sense.

`tags` (added 2026-12) runs parallel to `senses`: for each text, the label keys (`label.key`,
`DATA-060`) of that sense's tags, in order — the tags cards and the entry page draw before a sense
(`ENT-058`); `[]` for an untagged sense, a redirect's own text and notes. It is omitted when no text
of the row is tagged. `labels` maps every key used by any row to its text in the three UI languages,
as `contract/labels.json` has it, since the widget never opens the dataset. Both are additive:
earlier readers ignore them, and a reader treats a missing `tags` (or a projection without
`labels`) as untagged and shows a key missing from `labels` verbatim.

## Packs

```sql
-- packs/sentences.db (Mandarin, keyed by simplified headword) and sentences-yue.db (traditional)
CREATE TABLE sentence(id INTEGER PRIMARY KEY, zh TEXT, zh_alt TEXT,  -- zh: simplified (yue: traditional); zh_alt: other script
  en TEXT);
CREATE TABLE word_sentences(word TEXT PRIMARY KEY, ids BLOB) WITHOUT ROWID;  -- id list (plain), ranked per MED-047

-- packs/decomposition.db
CREATE TABLE decomp(ch TEXT PRIMARY KEY,   -- a character or a synthetic component id like '&U-i001;'
  ids TEXT,                                -- IDS string of the immediate decomposition, '' for a root;
                                           -- one sequence per character, chosen per note 24
  parts TEXT,                              -- JSON array of immediate parts (chars / synthetic ids), in IDS order
  radical TEXT, strokes INTEGER,           -- Kangxi radical char and total stroke count (nullable)
  name TEXT,                               -- curated radical/component name (en), nullable
  svg TEXT,                                -- SVG path data for unencoded components (1024 em box), nullable
  matches TEXT)                            -- JSON: per stroke, the path into `parts` ([0], [1,0] …) or null;
  WITHOUT ROWID;                           -- NULL when Make Me a Hanzi has no usable matches (DATA-197)
CREATE TABLE part_of(part TEXT PRIMARY KEY,  -- a component: a character or a synthetic id ('&U-i001;')
  chars TEXT NOT NULL)                     -- the rows built directly from it: every `decomp.ch` whose own
  WITHOUT ROWID;                           -- `ids` names `part` as a leaf (operators skipped, inline nested
                                           -- sub-sequences flattened, '？' never listed), as one string of
                                           -- code points in ascending order. Optional (added 2026-11, see
                                           -- note 23): a pack without it has no reverse index.
CREATE TABLE radical_index(number INTEGER PRIMARY KEY, chars TEXT NOT NULL); -- Unicode radical number → sorted characters
CREATE TABLE radical_alias(form TEXT NOT NULL, number INTEGER NOT NULL,
  PRIMARY KEY(form, number)) WITHOUT ROWID; -- headings and written forms, including shared forms
CREATE TABLE radical_form(form TEXT NOT NULL,  -- a row glyph written for a Kangxi radical other than
  radical TEXT NOT NULL,                   -- itself: 亻→人, 扌→手, 耂→老, 月→肉, 阝→阜 and 阝→邑
  PRIMARY KEY(form, radical)) WITHOUT ROWID;  -- (radical = the unified ideograph, as `decomp.radical`).
                                           -- Optional (added 2026-11, note 24).

-- packs/audio/catalog.json
-- { "mandarin": {"syllables": "cmn-syl", "words": "cmn-word", "ext": "opus",
--                "syllable_keys": ["a1",…], "word_keys": ["peng2_you5",…]},
--   "cantonese": {"syllables": "yue-syl", "ext": "opus", "syllable_keys": ["gaa3",…]} }
-- yue-syl holds only the syllables an entry of the Cantonese dataset is read with.
-- file = packs/audio/<dir>/<key>.<ext>; a key is the entry's reading_canonical syllables, lowercase,
-- 'u:' written as 'v', joined with '_' (words) — e.g. peng2_you5, lv4.
```

### `packs/english.db` — English → Chinese (ECDICT), shared by both modes (added 2026-12)

Read-only, versioned on its own (`meta.pack_version`), the same file for Mandarin and Cantonese.
Source: ECDICT (skywind3000/ECDICT, MIT © Linwei) at a pinned commit; `ecdict.csv` gives the rows,
`stardict.csv` adds part-of-speech shares and fills missing inflections. No English definitions.

```sql
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;
  -- pack_version, source_url, source_commit, source_sha256 (ecdict.csv), source_full_sha256
  -- (stardict.7z), corrections_sha256, licence ('MIT'), attribution, entry_count,
  -- rank_source ('wordfreq <version>'), build_commit
CREATE TABLE body_dict(id INTEGER PRIMARY KEY, dict BLOB NOT NULL);   -- one row: preset DEFLATE dictionary
CREATE TABLE en(key TEXT NOT NULL,        -- lookup key of the headword (below)
  id INTEGER NOT NULL,                    -- 0… in key order; rows of one key (march, March) most useful first
  word TEXT,                              -- headword as shown ("WeChat", "Marcus"); NULL = the key itself
  use INTEGER NOT NULL,                   -- usefulness, 0 = most useful … 255; its range is the frequency
                                          -- badge: 0–15 Top 1k, 16–47 Top 5k, 48–95 Top 20k, 96–255 none
  phon TEXT,                              -- IPA, normalised (ә→ə, '→ˈ, ,→ˌ, :→ː), without slashes; NULL if none
  forms TEXT,                             -- the headword's inflections, see Inflections; NULL if none
  PRIMARY KEY(key, id)) WITHOUT ROWID;
CREATE TABLE en_form(key TEXT NOT NULL,   -- key of an inflected form its ending does not lead home ("went")
  head TEXT NOT NULL,                     -- en.key of its headword ("go")
  form TEXT,                              -- its codes, for the first row of `head`; NULL = as en.forms says
  PRIMARY KEY(key, head)) WITHOUT ROWID;
CREATE TABLE body(block INTEGER PRIMARY KEY, data BLOB NOT NULL);     -- translations of the ids block*64 …
                                          -- block*64+63: raw DEFLATE (preset dict) of their texts joined by
                                          -- "\0"; a text is UTF-8 lines joined by "\n": "n. 银行, 堤, 岸\n[医] 库"
```

- **Keys**: NFKC, lower case, ’ and ` folded to ', runs of white space and of
  hyphens-between-letters folded to one space ("Seat-Belt" → "seat belt"), trimmed; accents kept.
  The app normalises a query the same way.
- **Inflections.** Codes: `p` past tense, `d` past participle, `i` present participle, `3` third person
  singular, `r` comparative, `t` superlative, `s` plural; several are written in the order `p d i 3 r t s`.
  `forms` = pairs of a code and a rule number, then the irregular ones spelled out: `i031/p:went/d:gone`.
  With the endings p/d `ed`, i `ing`, r `er`, t `est`, 3/s `s`, the rules are: 0 = word + ending; 1 = after
  a silent e (`liked`, `liking`), for 3/s `es`; 2 = y → i (`tried`, `cities`); 3 = last letter doubled
  (`stopped`).
  A query is a form of every headword whose `forms` give its key: try the stems its ending allows
  (`stems()` in `pipeline/packs/english_pack.py`, `EnglishForms.stems` in the app) and the `head`s of `en_form`.
- **Lines** of a text: each line may start with a part-of-speech marker (`n.` `v.` `vt.` `vi.` `a.`
  `adj.` `adv.` `prep.` `conj.` `pron.` `int.` `num.` `art.` `aux.`) or a field marker in brackets
  (`[医]`, `[计]`, `[网络]` …), then Chinese terms separated by `,` `，` `;` `；`. The app shows markers
  as labels and every Chinese term as its own tap target (no pre-computed links to Chinese entries).
- **Order and selection**: `DATA-177`, `DATA-178`.
- **Audio list**: the build also writes `packs/en/audio-words.txt` (one headword per line, most useful
  first). The web host generates one clip per word into `data/packs/audio-en/<slug[:2]>/<slug>.ogg`,
  slug = NFKD → ASCII, lower case, runs of anything but `a-z0-9` → `_`, trimmed of `_`. A missing clip
  is a 404; the app then speaks with the platform voice.

### `packs/grammar.db` — HSK grammar points and lessons, shared by both modes (added 2026-12)

`user_version = 1`. Built by `pipeline/packs/grammar.py` (`DATA-217`…`DATA-219`, `PIPE-083`). It is a file of its
own because its lessons keep their own licences (many are CC BY-NC-SA).

```sql
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;
-- pack_version, source_url, source_sha256, lesson_count, point_count, licences (JSON: SPDX id -> lessons)
CREATE TABLE body_dict(id INTEGER PRIMARY KEY, dict BLOB NOT NULL);  -- preset dictionary of lesson.body
CREATE TABLE category(id INTEGER PRIMARY KEY, en TEXT NOT NULL, hans TEXT NOT NULL, hant TEXT NOT NULL);
CREATE TABLE point(
  id INTEGER PRIMARY KEY, level INTEGER NOT NULL,   -- 1..7, 7 = band 7-9
  ord INTEGER NOT NULL,                             -- syllabus order within the level
  category INTEGER NOT NULL,                        -- a level's points of one category are consecutive
  hans TEXT NOT NULL, hant TEXT NOT NULL,           -- the syllabus text, e.g. 主语+把+宾语+动词+在/到+处所
  gloss_en TEXT NOT NULL, gloss_hans TEXT NOT NULL, gloss_hant TEXT NOT NULL);
CREATE TABLE lesson(
  id TEXT PRIMARY KEY,                              -- six of 0-9a-z, permanent
  slug TEXT NOT NULL,                               -- a-z0-9-, for the URL only; may change
  title TEXT NOT NULL,                              -- JSON runs
  levels TEXT NOT NULL,                             -- JSON array, ascending; [] = outside the syllabus
  body BLOB NOT NULL);                              -- zjson (raw deflate with body_dict)
CREATE TABLE point_lesson(point, ord, lesson, PRIMARY KEY(point, ord)) WITHOUT ROWID;
CREATE INDEX point_lesson_lesson ON point_lesson(lesson);
CREATE TABLE word(key BLOB PRIMARY KEY, hans TEXT NOT NULL, hant TEXT NOT NULL) WITHOUT ROWID;  -- the words with lessons
CREATE INDEX word_hans ON word(hans);
CREATE TABLE word_lesson(key BLOB, ord, lesson, PRIMARY KEY(key, ord)) WITHOUT ROWID;
-- key = entry.natural_key of the Mandarin dataset; Cantonese entries match word.hans + word.hant
CREATE TABLE sentence_word(id INTEGER PRIMARY KEY, key BLOB NOT NULL);  -- the entries named in example sentences, most used first
```

- **Runs**, the inline text of titles and bodies, are a JSON array of `{"t": text}`, `{"w": simplified,
  "h": traditional, "k": natural key}` (a dictionary word; no `k` when it has no entry) and
  `{"t": text, "u": url}` (a link), each with an optional `"s"`: 1 bold, 2 italic, 3 both.
- **Body**: `{"pat": [runs], "x": [block], "ex": [example], "see": [lesson id], "src": runs}` — patterns,
  explanation, practice sentences, related lessons, and the source with its licence. Absent when empty.
- **Example**: `[simplified, traditional, pinyin, english, words]`. `words` is a flat array of three numbers
  per word: characters (code points) since the end of the word before, its length, and its
  `sentence_word.id`, 0 for a word without an entry. Incorrect examples have no `words`.
- **Blocks** by `b`: `h` heading (`l` level 1 or 2, `r` runs), `p` paragraph (`r`), `pat` pattern (`r`), `ex` examples
  (`x`; `"bad": 1` marks incorrect sentences), `tab` table (`h` header cells, `c` rows, each cell runs),
  `ul` / `ol` list (`i` items). A reader skips a kind it does not know.

## Clarifications and changes made by the pipeline (2026-11)

These are the points where the first pipeline build had to pin something this file left open, or
change it. The app reads what is described here.

1. **Entry bodies omit defaults** — see "Omitted defaults" above (schema change).
2. **`natural_key`** hashes the reading *with the source capitalisation* (CC-CEDICT `Wang2` / `wang2`),
   because `reading_canonical` is lowercase and 王 `Wang2` / 王 `wang2` would otherwise collide in the
   unique index. Cantonese uses the Jyutping canonical reading. Entries without a reading and
   dictionary entries backfilled from Unihan keep the original empty reading for key generation
   so saved links survive the upgrade. Unihan-only entries keep their normal keys. The app
   never computes a natural key; it only looks stored keys up.
3. **`entry.syllables` / `tones`** keep one token per source reading token, including punctuation
   tokens (`,`, `·`) and Latin/digit tokens (lowercased, tone 0), so they stay aligned with the
   headword's code points. **`reading.key`** (and `reading.tones`, `abbr_idx` syllable lists) drop
   every token that is not `[a-z0-9ü]+`, so the key equals its own `SRCH-010` normalisation.
4. **`headword.kind`**: 0 = the raw simplified / traditional form; 1 = NFKC + middle-dot folded form
   when different from the raw form; 2 = the full `SRCH-010` matching key of the form (lowercased,
   separators → space) when different from both; 3 = radical form (a CJK Radicals Supplement / CJK
   Strokes code point whose equivalent unified ideograph is the headword). A normalised query is
   looked up with `key = ?` over all kinds. Kind-3 keys are *not* `SRCH-010`-normal (step 6 would
   delete them): look a single radical code point up before normalising.
5. **Word probability** (`DATA-110`…`DATA-113`): there is no `word_freq` table. A headword form is a
   word when the headword index has a segmentable entry for it, and its log-probability is
   `max(entry.ulp) / 100` over those entries — returned by the same batched headword lookup. `ulp` is
   the **language model's unigram of the entry's word** (natural log × 100, the unquantised value
   behind `lm_entry.lm_unigram`): for Mandarin the blend of the libime unigram and the frequency
   list, for Cantonese the frequency table. A word no corpus observed gets the smoothed value — a
   flat one below every observed word for multi-character words, a lower one for a single
   character, the lowest for a Unihan-only character. The app's unigram DAG (`TXT-012`, used when the
   language-model file is absent) and its bigram lattice therefore score on one scale. The Mandarin
   frequency list repeats a word's count under its traditional forms; such a copy is not evidence
   for another entry whose *simplified* form it is (龢 / 龢, 妳 / 妳) and is dropped before ranking.
6. **`entry.freq_rank`**: position of the form in the frequency list (1-based, ties broken by form);
   entries the list lacks are ranked after it by their observed LM unigram (meta `freq_rank_lm_fill`
   = 1); everything else, and every Unihan-only entry, has 1000000.
7. **`hsk_row.row_id`** is the syllabus `word_index` (1…11000, identical in both datasets);
   `sort_key` / `hsk_char.sort_key` = toneless reading + TAB + numbered reading (`ü` → `v`), compared
   bytewise. In the Cantonese dataset rows without Jyutping sort after the others of their level
   (already reflected in `ord`).
8. **Card summary**: there is no `gloss` column; a card's definitions come from the body (the entry's
   display senses; for a redirect its header text and the target's senses; for a notes-only entry the
   text of its notes). The widget projection keeps its own `gloss` string.
9. **LM file**: `lm_entry` has a row for every entry; Unihan-only entries carry `lm_word = -1`,
   `lm_unigram = 0`. Codebooks are ascending: code 0 is the lowest (most negative) value.
   `abbr_idx` postings carry no note ordinal; `alt` is 0 main, 1 `also_pr`, 2 `taiwan_pr`.
10. **`content_hash`** = sha256 over every table in name order; per table `T` + name + NUL, then each
    row in primary-key (all-column) order, each value as a type tag plus payload — `N` (null),
    `I` + u32be length + decimal text, `F` + 8-byte big-endian double, `S` / `B` + u32be length +
    UTF-8 / raw bytes — followed by `\n`. The meta rows `content_hash` and `built_at` are skipped.
11. Extra `meta` keys: `max_syllable_len`, `freq_rank_lm_fill`.
12. `label` rows: `contract/labels.json` is the reviewed source (`PIPE-079`); `hsk_pos_label` likewise.
13. **`merge_group.variants`** lists the members' alternate-script forms without the group's own
    displayed headword (里 → `["裡","裏"]`); a group still needs two or more members and two or more
    distinct alternate forms before that exclusion (`DATA-080`).
14. **Radical forms** (`headword.kind` 3): a CJK Radicals Supplement / CJK Strokes code point keys the
    entries of its `EquivalentUnifiedIdeograph.txt` ideograph and, when that ideograph is itself a
    radical variant (`kRSUnicode` residual 0), of the radical's main ideograph in `CJKRadicals.txt`
    (⻊ → 𧾷 and 足).
15. **Unihan-only entries** are not created for a compatibility ideograph whose NFKC form is a unified
    ideograph that has an entry (its folded key would duplicate that character's card).
16. `audio_key`, `asset_packs` and `decomposition_hashes` are filled from `pipeline/out/packs/` when the
    packs exist at dataset build time (build packs first, then datasets); otherwise NULL / `[]` / `{}`.
17. Shared data files in `contract/`: `labels.json`, `normalisation-vectors.json`, `golden-queries.json`
    (data-level lookups with expected entries for the fixture and the full datasets; types are described
    in the file), `lm-quality.json` (`PIPE-075`), `fixture/` (output of `build.py --fixture`).
18. **Primary-reading rank** — `entry.flags` bits 4–7 (`(flags >> 4) & 15`, capped at 15): the entry's
    position among the entries that share its headword (simplified form in the Mandarin dataset,
    traditional in the Cantonese one); 0 = the primary reading. Order: own HSK level, lowest first
    (行 xíng L3 before háng L5) → for a single character the Unihan reading order (`kHanyuPinlu`
    corpus counts, then `kMandarin`; Cantonese: `kCantonese`) → common before proper noun → entries
    with senses before pure variants → more senses → id. The app uses it (a) to pick the **one**
    entry standing for a bare headword — a passage segment's default reading, a decomposition row —
    as (Unihan-only last, rank, common before proper, frequency rank, id), and (b) as the last key
    before the id in every ranked list (`SRCH-070`: …, common before proper, rank, id), so 石 lists
    shí before dàn. `hsk_char.entry_id` is the rank-0 entry unless an HSK row names the character.
    The `abbr_idx` postings of one word list its primary reading first (ties of the unigram order).
19. **`english_word`** (optional table; `meta.english_word_total` = token count of the source corpus):
    the 10,000 most frequent English word forms with their corpus counts
    (`pipeline/sources-pinned/freq/en_common.tsv`), plus — with `freq` 0 — words the definitions use
    in lowercase in at least five senses and that are a complete reading in the dataset's syllable
    inventory. It answers "does this romanised query read as English?" for side selection
    (`SRCH-024`, `SRCH-027`): a `ROMANISATION` query forces the Chinese side when the English side
    has no match, **or** when the Chinese side has a whole-query match (a dictionary entry in the
    `MATCHES` section) and the query (i) is not made of words of this table only and (ii) is not
    likely the start of one — the share `sum(freq of the words starting with the last word) /
    english_word_total` is less than a tenth of the probability (language-model unigram less token
    cost) of the best whole-query Chinese match. `nh`, `dian`, `xuexi`, `ren`, `hao` force Chinese;
    `hen`, `fan`, `long`, `can`, `sang` (English words) and `ca` (start of `can`, `call`, …) keep the
    remembered side. A query made of words of this table is combined (`SRCH-060`) only through its
    full-syllable readings. Without the table the app applies the plain "no English match" rule.
    Whatever the rules above select, a side with no result at all never wins over a side that has
    some: the app then forces the side that answers the query (`love` → English, also when Chinese
    is the remembered side); like every forced side it is not persisted (`SRCH-026`).
20. **Passage segmentation** (`TXT-012`, `TXT-026`): with `has_frequency_data`, `has_bigram_model` and
    the language-model file present, the app decodes a character lattice whose edges are the
    segmentable headwords of the run — language-model word and unigram from `lm_entry`, bigram blocks
    of the distinct left words, `-20` for an unknown character or a Unihan-only entry — with `k = 1`
    and a per-word penalty of 1 nat (a near tie goes to the longer dictionary word). Two batched
    reads are added to the headword lookup: `lm_entry` and `bigram`. Segmentation never reads the
    combination model (note 25).
21. **`reading_display`** attaches a comma token to the syllable before it (`yī bù zuò, èr bù xiū`);
    `syllables`, `tones` and `reading_canonical` keep one token per source token (note 3), so a
    display string may have fewer space-separated parts than `tones` has elements.
22. **Combinations** (`SRCH-063`, `SRCH-065`): from the decoder's ranked list (note 25), the first 12
    distinct sequences (by headword list) are the candidates, a sequence whose concatenated text is the
    simplified or traditional headword of a whole-query match being left out. A candidate is shown when
    its score is within 4 nats of the best candidate and at least −6.5 nats per syllable (the syllables
    of its words). Nothing else takes part — no score or count of whole-query words, no exemption for
    typed syllable boundaries. The shown sequences are grouped: those with the same word boundaries
    form one row (ranked by its best sequence), each slot listing up to 4 distinct headwords in rank
    order; at most 3 rows. A row offers the cross-product of its slots. A letter typed as a word of its
    own counts as spelled in a query of English words (`wo shi yi g`).
23. **`part_of`** (decomposition pack, 2026-11): the reverse component index of the entry page's PARTS
    tab ("Appears in"). Additive: the pack's `user_version` stays 1 and `decomp` is unchanged; a reader
    treats a pack without the table as "no reverse index" and never scans `decomp` to build one
    (`ARCH-023`). Keys are exact components (亻 and 人 are separate rows); a character that reaches a
    component only through another encoded character is not listed under it (孬 = ⿱不好 is listed
    under 好, not under 女). The pack's sha256 changes with the table, so `asset_packs` /
    `decomposition_hashes` of a dataset built before the pack are stale until the next dataset build
    (the app reads neither; the Web manifest hashes the pack when it is staged).

    The optional `radical_index` and `radical_alias` tables support a separate “By radical” view.
    Each character is indexed under every `kRSUnicode` number for itself and its normalized form.
    Residual stroke counts and simplified forms of one number do not duplicate a result.
    Readers merge all numbers for the selected form, remove duplicates and the query itself,
    then apply the same script and ranking rules as “Appears in”. Older packs omit this view.

24. **Sequence choice and `radical_form`** (decomposition pack, 2026-11). A character's `ids` is
    BabelStone IDS.TXT's sequence for the preferred region (G for characters of simplified
    headwords and what they reach, T then H for traditional-only ones) unless that sequence falls
    short: a part that is unencoded (`{97}` → `&U-i097;`) or unknown (`？`), or the character's
    radical (`kRSUnicode`, first value) neither a part nor inside one. Then the candidates — the
    preferred sequence, the character's other IDS.TXT sequences in file order, Make Me a Hanzi's
    `decomposition`, and the IDS.TXT sequences with unencoded components spelt by the file's own
    replacement fragments — are ranked: every part encoded and the radical among or inside the parts,
    then every part encoded, then fewest unencoded parts and fewest unknown parts; ties go to fewer
    inline nested groups, then to the order above. 我 = ⿰手戈 (IDS.TXT's alternative ⿰⿱㇒扌戈, the
    nested ⿱㇒扌 being 手 as written in 我), 会 = ⿱𠆢云, 街 = ⿻行圭. `part_of` is built from the
    stored sequences. `radical_form` lists the forms a reader should take as a radical when marking
    a character's radical among its parts (都 = ⿰者阝 with radical 邑); it comes from CJKRadicals.txt,
    the CJK Radicals Supplement (by name), Unihan forms with no residual strokes (`kRSUnicode` x.0,
    x.-n) and the shared forms 月 (肉) and 阝 (邑). Additive like note 23: `user_version` stays 1 and a
    reader treats a pack without the table as "no extra forms".

25. **Combination model** (`DATA-156`, `PIPE-087`, 2026-11): the Mandarin companion carries a second
    model used only by the combinations (`SRCH-062`): `unigram2` (`u2`, the first word of a sequence
    and the backoff distribution), `bigram2` and `trigram`, from libime folded onto headwords and
    merged with subtitle n-gram counts, pruned to a byte budget. The app reads, per combination
    search: the `abbr_idx` postings as before (the 40 words per span are still chosen by
    `lm_entry`'s unigram); `unigram2` blocks of the lattice words (one `IN` read), whose value replaces
    each edge's unigram; `bigram2` blocks of the left words; then, after the k-best decode (k = 8,
    beam 18), the trigram rows of the distinct contexts of the first 300 multi-word paths in one read
    (`json_each` + the max-key subquery above). For every word from the third on, the bigram
    conditional is replaced by the trigram value, or by the context's backoff plus the bigram
    conditional (backoff 0 for a context without a row), and the list is re-sorted in decoder order.
    Without the tables (an older Mandarin file, the Cantonese companion) the app uses `bigram` and the
    `lm_entry` unigrams and does not rescore; note 22 applies either way. **Schema version:** the
    change is additive to the companion — an older reader ignores the tables and keeps the segmentation
    model, a newer one detects them at first use — so, as for notes 23 and 24, `schema_version` did not change.

26. **Word choice** (`DATA-157`, `TXT-027`, 2026-12): the Mandarin companion carries a network that picks the entry of
    a word from its sentence. Row `model` is `pipeline/word_choice/model/c.bin` as it is; row `forms` is JSON made for
    this dataset by `pipeline/szdict/word_choice.py`: `forms` maps a written form to its choices, the usual one first,
    each `[row in the model, flags, entry in Simplified text, entry otherwise, [all entries it stands for]]` with row
    -1 for an answer the model does not know and flags 1 = the usual choice, 2 = written like a Traditional text.
    `WordChoice.kt` reads both at the first analysis. The table is additive as in note 25: an older reader ignores
    it, and without it the app orders entries by frequency. `schema_version` did not change.

## Schema version 3 (2026-12) — what changed from version 2

Size pass (`PERF-070`): `mandarin.db` 34.7 → 27.0 MB, `cantonese.db` 43.2 → 32.9 MB; Brotli downloads
17.6 → 11.5 MB and 23.6 → 14.1 MB. Every entry and every "containing" result is unchanged.

- `entry.body` is gone; bodies are compressed 64 to a row of `body`, with more defaults left out.
- `entry.natural_key` is NULL where it can be derived, and its index is gone: `natural_order`.
- `substr_idx` is gone; `char_idx` answers "containing" (`DATA-074`) and has the extra key `''`.
- `meta.schema_version` / `PRAGMA user_version` = 3. The app still opens versions 1 and 2 (a web visitor's
  stored file, until the update is installed); there a "containing" query with a non-Hanzi character
  finds nothing.

## Schema version 2 (2026-11) — what changed from version 1

Size pass (`PERF-070`): `mandarin.db` 61.1 → 34.6 MB, `cantonese.db` 87.5 → 43.0 MB, same query shapes.

- `entry.body` is compressed against a 32 KiB **preset dictionary** stored in `body_dict` (trained by
  `pipeline/make_body_dict.py`, committed as `pipeline/data/body-dict-<id>.bin`). The app sets it on
  its raw inflater; the pipeline's `enc.unzjson(blob, zdict)` is the reference.
- `entry.gloss` is gone (cards are built from the bodies they hydrate anyway).
- `word_freq` is gone; `entry.ulp` carries the value (note 5). `entry_freq` (an index no query used) is gone.
- `entry.natural_key` is an 8-byte BLOB instead of 16 hex characters; `hsk` / `hsk_via` are `''` when empty.
- `entry.reading_display`, `syllables`, `tones` are NULL where the app derives them from `reading_canonical`
  (`Romanisation.display` / `parseCanonical`; the pipeline stores the value whenever its own rendering of
  the canonical reading differs).
- `within` is gone: inside-words rows are computed on demand (`DATA-102`) — for all cards of a page
  with one batched headword lookup of their sub-spans (both scripts), ordered longest span first,
  then start, then the canonical projection order (Unihan-only last, HSK-capped frequency rank (`SRCH-070`), common before
  proper, reading rank, id).
- `meta.schema_version` / `PRAGMA user_version` = 2. The app still opens a version-1 file; `com.szdict.core.api` is unchanged.
