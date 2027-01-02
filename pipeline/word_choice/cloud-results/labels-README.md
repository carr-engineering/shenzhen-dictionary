# Labels for word choice

`train.jsonl` (9,409 sentences) and `test.jsonl` (1,893 sentences) say, for each ambiguous written form in a sentence, which entry of our dictionary it is. For example, 还 in 我要去图书馆还书 is the entry read huán.

**No native reader has checked these labels.** Sonnet agents made them, and I (the managing agent) settled the disagreements. Numbers measured on them compare systems with a careful model's opinion, not with the truth. The one exception is the lesson pinyin in `../gold.py`, which people wrote.

## A row

`{"id","set","src","lic","script","text","words":[[start,length,"Traditional reading",how]],"names":[[start,length,"P"|"L"]]}`

- `how`: `l` a labeller chose it; `d` not asked, today's entry stands; `e` a labeller corrected a word that was not asked; `x` no entry fits; `c` left open; `n` inside a name.
- `P` is a person, `L` a place. `adj` lists what was decided after two labels differed.
- `src` and `lic` give the source and licence of every row.

## Method

1. **Closed questions.** The labeller sees the sentence with today's cut and picks a letter for each marked word. The legend gives reading and gloss. They can also answer "other cut" or "none fits". `batch.py` checks the form of every line, and broken lines go back. Rules: `INSTRUCTIONS.md`.
2. **Pilot** on 200 lesson sentences, two labellers who did not see the pinyin: 282 of 287 (98.3%) and 283 of 287 (98.6%) agreed with it. On the less usual readings it was 29 and 30 of 32. The target was about 98%, so one round was enough.
3. **Training set**, two rounds. The first has 8,111 sentences: 2,000 of ordinary running text, 700 with likely names, the rest searched by form and guessed reading. The second has 1,298 sentences where a first scorer and today's app disagreed.
4. **Second label** on 1,101 training sentences: 795 picked at random (about 10% of the first round) and 306 where the first answer was "none fits" or went against a strong pattern. The second round has no second labels.
5. **Test set**, two labels each, letters in opposite order. Every disagreement was decided in `decisions.txt`; those 189 rows are marked.
6. **Separation.** Test texts are other works than the training texts. Sentences sharing 35% or more of their five-character pieces with a test sentence, a lesson or one of the three books were left out of training; a last check found none.

A guessing script (`hints.py`) only helped to find sentences. Labellers never saw its guesses.

## Agreement between two labellers

| Set | Sentences | Marked words labelled by both | Same answer |
|---|---|---|---|
| Test a, hard readings (three rounds) | 1,263 | 2,531 | 98.5% |
| Test b, the three books | 400 | 416 | 99.3% |
| Test c, names | 230 | 226 | 100% |
| Training, double-labelled part | 1,101 | 2,195 | 98.7% |

Agreement is not accuracy: both labellers are the same model and can share a mistake. Names agree far less. In the double-labelled training part, 146 of 1,101 sentences differ in a name.

## Counts

`COUNTS.md` lists every form and reading. In the hard set, all 50 forms have at least 20 labelled words. These readings stayed under the 5 examples asked for: 长 zhǎng 1, 看 kān 1, 落 là 2, 着 zhù 3 and zhuó 3, 转 zhuàn 4, 量 liáng 4. The test texts held no more.

## Sources and licences

| Source | Training | Test | Licence |
|---|---|---|---|
| Tatoeba | 1,705 | - | CC BY 2.0 FR, sentence number in `src` |
| CPP from g2pM | 3,108 | 283 | Apache-2.0; its text comes from Wikipedia |
| AISHELL-3 transcripts | - | 559 | Apache-2.0 |
| Project Gutenberg: 魯迅 (three books), 葉紫, 文康, 吳趼人 | 4,596 | - | public domain |
| Project Gutenberg: 郁達夫, 穆時英, 朱自清, 劉鶚, 吳敬梓, 曹雪芹 | - | 651 | public domain |
| The three books in the app | - | 400 | public domain |

一件小事 is one of the app's books, so it was cut out of 魯迅's 吶喊 before training. Chinese Wikisource was planned but refused most requests (HTTP 429, too many requests), so it is not used.

## Weaknesses

- One model labelled everything, and an agent of the same family decided the disagreements.
- Labellers saw today's cut and changed it only when it was wrong. The cuts therefore favour today's app; `../RESULTS.md` has a blind check.
- Names are uneven. The rules did not settle dynasties, temple names, stations or names inside organisations.
- Much of the public-domain text is from older novels, so old uses are over-represented.
- Readings that differ only by the neutral tone count as equal. For 血, 场 and 杆 the choice between two accepted readings is partly taste.

## Files

| File | Purpose |
|---|---|
| `harvest.py`, `pool.py` | Collect sentences from the downloads, cut them, find the words to ask |
| `pick.py`, `pick_more.py`, `pick_hlm.py`, `pick_near.py`, `pick_second.py`, `pick_round2.py` | Choose sentences |
| `options.py`, `batch.py`, `collect.py` | Answer options, batches, reading the answers |
| `adjudicate.py`, `decisions.txt`, `train_decisions.txt` | Compare two labels; decisions on the differences |
| `make_test.py`, `make_train.py`, `counts_md.py`, `pool_counts.json` | Write the final files |
| `cpp_rows.py` | Turns 31,100 human-labelled CPP sentences into extra training rows (rebuilt, not committed) |
| `book_diff.py`, `book_score.py`, `book_readings.jsonl`, `book_cuts.jsonl`, `book_decisions.txt` | Blind check of every place in the three books where the systems differ |

The raw answer files are not committed; the scripts expect them in a work folder named by `SZ_WORK`.
