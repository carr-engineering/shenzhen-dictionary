# Dataset pipeline

Builds the Mandarin and Cantonese datasets, their language-model companion files and the widget
projections in the physical format of `contract/SCHEMA.md` (logical spec: `docs/07-data.md`).

```sh
uv run pipeline/fetch.py                 # download the pinned large sources into pipeline/sources/ (SHA-256 checked)
uv run pipeline/build.py                 # full build -> pipeline/out/
uv run pipeline/build.py --only mandarin # one dataset
uv run pipeline/build.py --fixture       # small fixture -> pipeline/out/fixture/ (committed copy: contract/fixture/)
uv run --with pytest --with numpy pytest pipeline/tests
```

Python 3.12+ with numpy (declared in the scripts' PEP 723 headers, so `uv run` installs it); the rest is the
standard library. Reading the libime model needs Python 3.14 (`compression.zstd`) or the `zstd` command.

- `sources.lock.json` — URL + SHA-256 of every downloaded input; `sources-pinned/` — small committed
  inputs (HSK parser outputs, the Mandarin frequency list, `freq/en_common.tsv`: the 10,000 most
  frequent English word forms used for search side selection); `refs/` (repository root) —
  CC-CEDICT, CC-Canto, the Cantonese readings file, Tatoeba `yue`.
- Audio: the 16 kbps Opus release zips of
  [carr-engineering/shenzhen-mandarin-audio](https://github.com/carr-engineering/shenzhen-mandarin-audio),
  pinned in `sources.lock.json` (`audio_*`); `packs/build_packs.py --only audio` builds the audio pack
  from them, dropping the broken recordings it lists and the Cantonese syllables no entry is read with.
  That needs the Cantonese dataset, so after a first build on a new machine run it and `build.py` once
  more. To try a fix before it is released, build from a checkout with
  `--audio-repo ../shenzhen-mandarin-audio`, then pin the new release's zips.
- English → Chinese pack (`DATA-174`…`DATA-179`, `PIPE-067`): ECDICT
  ([skywind3000/ECDICT](https://github.com/skywind3000/ECDICT), MIT © 2017 Linwei) at a pinned commit —
  `ecdict.csv` and `stardict.7z` in `sources.lock.json` (`ecdict_*`); `fetch.py` unpacks `stardict.csv`
  from the 7z with py7zr (pinned in its PEP 723 header, so `uv run` installs it) and checks all three
  SHA-256s. `uv run pipeline/packs/build_packs.py --only english` writes `out/packs/english.db` and
  `out/packs/en/audio-words.txt` (about a minute; the build fails above 5,000,000 bytes under gzip −9). To
  correct or add a word, edit `sources-pinned/english/corrections.tsv`. Rows are ordered with [wordfreq](https://github.com/rspeer/wordfreq)
  (version pinned in the script header; its data, CC BY-SA 4.0, only orders rows at build time and is not
  shipped). `uv run --with pytest pytest pipeline/packs/test_packs.py` checks it.
- Grammar pack (`DATA-217`…`DATA-219`, `PIPE-083`): the HSK grammar points and lessons of
  [hsk-syllabus-vocabulary-parser](https://github.com/Punpuf/hsk-syllabus-vocabulary-parser), pinned in
  `sources-pinned/grammar/`. After changing lessons there, copy them with
  `<parser>/.venv/bin/python pipeline/packs/pin_grammar.py <parser>` (`<parser>` is that checkout; it leaves out
  the lessons written by AI), then run
  `uv run pipeline/packs/build_packs.py --only grammar` and rebuild both datasets, which flag the words
  that have lessons. `sources-pinned/grammar/point_glosses.tsv` (the point descriptions) is edited here.
- `data/` — syllable inventories, aliases, fixture selection and [GF 0012 reference for offline comparisons](data/gf0012/README.md).
- `szdict/` — the code: `norm` (SRCH-010/013), `roman`, `senses` (note-convention parser), `mandarin`,
  `cantonese`, `hsk`, `unihan`, `lm`, `core` (indexes + SQLite writer), `validate` (DATA-200 gates).
- `out/build-report.json` — counts, gate results, substitutions.
- Language model: the Mandarin companion (`out/mandarin-lm.db`, about 14 MB) holds the segmentation
  model (libime unigrams and bigrams) and the combination model (`szdict/lm_ngram.py`: libime folded
  onto headwords and merged with OpenSubtitles 2018 zh_cn n-gram counts, `szdict/subs.py`, digits read
  out by `szdict/textnorm.py`; trigrams; pruned to `Config.lm_ngram_budget_bytes`). The subtitle
  corpus is optional in the lock file; its counts and the ARPA arrays are cached under
  `sources/cache/` (about 25 s to rebuild). Its quality gate runs in the app's JVM tests
  (`CombinationQualityTest`, thresholds in `contract/lm-quality.json`).

For [Cantonese stroke order, references and adding new animations](strokes/README.md), use the separate stroke generator. The stroke library already includes these additions.

The decomposition pack indexes all Unicode radical numbers for lookup, including alternate
headings. Build it with `uv run pipeline/packs/build_packs.py --only decomposition` before
the dictionary build. The Cantonese import also fills missing single-character readings
from Unihan. See the [reading review and reproduction steps](reports/cantonese-readings.md).
