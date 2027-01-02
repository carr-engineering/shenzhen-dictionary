# Word choice: today's app and proposals A, B and C compared

**Recommendation: build C into the app.** It has the fewest reading errors on every test set; on four of the eight it leaves less than half of the errors of A or B. It removes 60% of today's reading errors on the book test set and about 55% over the three whole books. One gate point is missed: in books 75% of the rare readings are right (36 of 48), not 80%. Speed on a phone has not been measured, so the first step in the app is a timing test with today's segmentation as the fallback.

No native reader has checked the labels. "What is measured and what is judged" says which numbers depend on them.

## The systems

- **Today:** the app's segmentation, ported to Python in `appseg.py`. It finds the most probable chain of dictionary words. All entries of one written form share one score, so the sentence cannot choose between readings.
- **A:** today's cut, then two data fixes and small tables: how likely an entry is after or before a given word. 0.27 MB.
- **B:** a CRF (conditional random field). It adds up learned weights for clues around each possible word and finds the best chain, so it can also change the cut. 1.05 MB. "Without names" leaves out its edges for names, which did more harm than good.
- **C:** today's cut, then a small neural network picks the entry of each word that has several. Every character becomes a list of 128 learned numbers. Four layers of convolution mix each character with its neighbours, and one attention step lets the word look at the whole sentence. The result is compared with a learned vector for each entry. The output is a probability for every entry. 1.44 MB with 8-bit weights.

C learned from a **teacher**: a large Chinese language model (MacBERT-base, Apache-2.0, about 200 MB as we store it) trained on our labels. The teacher then labelled about 660,000 raw sentences with probabilities, and the small network learned to imitate them. The teacher itself is too large for the app.

## Results

Reading errors, fewer is better. "Strict" accepts one answer per word.

| Test set | Characters | Today | A | B without names | C |
|---|---|---|---|---|---|
| d: pasted modern text, ordinary, 480 sentences | 13,738 | 117 (99.15% right) | 38 (99.72%) | 32 (99.77%) | **13 (99.91%)** |
| e: pasted modern text, hard, 480 | 14,251 | 352 (97.53%) | 241 (98.31%) | 253 (98.22%) | **86 (99.40%)** |
| b: books, Traditional, 400 | 8,764 | 58 (99.34%) | 43 (99.51%) | 39 (99.55%) | **23 (99.74%)** |
| b: the same in Simplified | 8,764 | 60 (99.32%) | 50 (99.43%) | 36 (99.59%) | **25 (99.71%)** |
| a: hard readings, 1,263 | 26,834 | 687 (97.44%) | 376 (98.60%) | 352 (98.69%) | **148 (99.45%)** |
| c: names, 230 | 5,145 | 46 (99.11%) | 32 (99.38%) | 30 (99.42%) | **12 (99.77%)** |
| Lessons, Simplified, human pinyin | 32,124 | 89 (99.72%) | 81 (99.75%) | 55 (99.83%) | **45 (99.86%)** |
| Lessons, Traditional | 32,124 | 88 (99.73%) | 75 (99.77%) | 57 (99.82%) | **45 (99.86%)** |

13 of the lesson errors of every system are 那 read nèi, a spoken variant of nà.

| Measure | Set | Today | A | B without names | C |
|---|---|---|---|---|---|
| Rare readings right | a | 36.8% (208/566) | 54.8% (310/566) | 53.9% (305/566) | **84.6% (479/566)** |
| | b, both scripts | 20.8% (10/48) | 41.7% (20/48) | 37.5% and 45.8% | **75.0% (36/48)** |
| | c | 29.0% (9/31) | 61.3% (19/31) | 51.6% (16/31) | **90.3% (28/31)** |
| | d | 44.8% (26/58) | 56.9% (33/58) | 60.3% (35/58) | **87.9% (51/58)** |
| | e | 34.9% (118/338) | 45.0% (152/338) | 45.9% (155/338) | **87.0% (294/338)** |
| | lessons, Simplified | 18.4% (7/38) | 89.5% (34/38) | 89.5% (34/38) | **92.1% (35/38)** |
| Common readings right | a | 83.7% | 94.7% | 96.1% | **97.2% (1,921/1,976)** |
| | b, Traditional | 94.7% | 96.8% | **97.9%** | 97.1% (367/378) |
| | d | 88.6% | 98.3% | 98.8% | **99.2% (741/747)** |
| Right entry | a | 68.8% | 81.3% | 82.7% | **90.9% (2,310/2,542)** |
| | d | 81.1% | 92.3% | 93.3% | **96.4% (776/805)** |
| Average over the readings | a | 65.6% | 76.2% | 76.8% | **90.4%** of 314 |

The cut of C is today's cut, and so are the names it finds. `COMPARE.md` has every table, with B including names.

**Is the difference real?** A paired bootstrap draws the test sentences again at random many times. If the 95% interval includes 0, chance could explain the difference. Reading accuracy, in points:

| Set | C minus today | C minus A | C minus B without names |
|---|---|---|---|
| a | +1.81 to +2.21 | +0.71 to +1.01 | +0.63 to +0.88 |
| b, Traditional | +0.25 to +0.59 | +0.11 to +0.38 | +0.08 to +0.33 |
| c | +0.40 to +0.99 | +0.16 to +0.65 | +0.14 to +0.61 |
| d | +0.61 to +0.91 | +0.10 to +0.28 | +0.06 to +0.21 |
| e | +1.61 to +2.14 | +0.88 to +1.33 | +0.98 to +1.40 |
| Lessons, Simplified | +0.08 to +0.19 | +0.07 to +0.16 | -0.01 to +0.07 |

**Design or data?** C saw more labels than A and B. `fit_more.py` fits A and B again on all of them (65,881 rows):

| Errors | a | b, Traditional | c | d | e | Lessons, Simplified | Size |
|---|---|---|---|---|---|---|---|
| A, all labels | 277 | 33 | 28 | 36 | 158 | 74 | 1.07 MB |
| B without names, all labels | 340 | 39 | 26 | 80 | 193 | 53 | 1.05 MB |
| C | 148 | 23 | 12 | 13 | 86 | 45 | 1.44 MB |

So the labels help A clearly, but most of C's lead comes from its design. B gets worse on ordinary text, probably because the packages are mostly hard sentences and shift it towards rare readings.

## Words that can be read two ways

**Fair score.** For 1,672 test words where today, A, B, C or the teacher differed from the label, two new labellers marked every acceptable reading. They saw neither the label nor any system. 251 undisputed words were mixed in, and both labellers put the label first on all of them. Only 45 words got a second accepted reading: 19 that go either way (當月, 當晚) and 26 where both labellers rejected the label, which was probably wrong.

| Errors, fair | a | b, Trad. | b, Simp. | c | d | e |
|---|---|---|---|---|---|---|
| Today | 673 | 55 | 57 | 46 | 116 | 341 |
| A | 361 | 40 | 47 | 32 | 37 | 231 |
| B without names | 337 | 37 | 34 | 30 | 32 | 242 |
| C | 139 | 21 | 23 | 12 | 13 | 80 |

The questions were collected with an earlier model of C, so a new difference of the chosen model still counts as an error.

**The list for a tapped word.** Share of words with several readings where an accepted reading comes first, and where it is among the first two:

| Set | Words | Today first | C first | Today in two | C in two |
|---|---|---|---|---|---|
| d: pasted, ordinary | 747 | 84.2% | **98.5%** | 99.6% | 99.9% |
| e: pasted, hard | 1,065 | 68.2% | **92.9%** | 99.0% | 99.8% |
| b: books, Traditional | 383 | 86.2% | **95.3%** | 100% | 100% |
| a: hard readings | 2,370 | 71.8% | **94.5%** | 97.8% | 99.8% |

Most of these words have only two readings, so "in two" is easy.

**How sure C is.** Its raw probabilities are too confident. Dividing the scores by one number (1.9, fitted on held-out training rows) corrects that. All test sets together:

| Probability of the first choice | Words | Right |
|---|---|---|
| 99% or more | 2,565 | 99.8% |
| 90 to 99% | 1,642 | 97.3% |
| 70 to 90% | 601 | 84.4% |
| under 70% | 324 | 63.9% |

A mark on words under 90% would fall on 5% of the words with several readings in ordinary pasted text and catch 9 of the 11 wrong first choices there. The app can use one model for three things: speech takes the first reading, a tapped word lists all by probability, and pinyin over text shows the first with a small mark when it is unsure.

## Whole books

Today and C read 455 words differently in the three books (85,989 characters). Two labellers judged all of them blind and gave the same first answer for 447.

| | Places |
|---|---|
| C puts a wrong reading right | 378 |
| C makes a right reading wrong | 65 |
| Both wrong | 4 |
| Labellers differ | 8 |

That is 313 fewer errors. Test set b puts today's errors in the whole books at about 570 (95% interval 410 to 740), so about 55% are gone (between 42% and 77%). The earlier check gave 178 for A and 201 for B without names. C most often goes wrong with 當, 喝, 種 and 呵.

## The gate

| Gate | A | B without names | C |
|---|---|---|---|
| Half of the reading errors in books gone | **Missed**: 26%; whole books 32% | **Missed**: 33%; 36% | Passed: 60% (interval 43 to 76%); whole books about 55% (42 to 77%). The intervals reach below 50% |
| Rare readings at 80% or more | **Missed** | **Missed** | Passed on a, c, d, e and lessons (85 to 92%). **Missed in books: 75%** (36/48) |
| No loss on common readings | Passed | Passed | Passed: above today on every set |
| Cut no worse | Passed: unchanged | **Missed** by up to 0.27 points of F1 | Passed: unchanged |
| At most 3 ms per 100 characters | Not known | Not known | **Not known on a phone.** In Java on our server 0.8 ms once warm, 2.3 to 2.7 ms for the first pass, for the network alone |
| At most 2 MB | Passed | Passed | Passed: 1.44 MB, and 0.12 MB for the table of choices |

48 rare readings in the book set are few: the last three models of C that were tested got 35, 37 and 36 of them. In Python, C takes 3.1 ms per 100 characters and today's segmentation 0.6. Python time is not app time, and neither is Java on a server.

## Tried in the app's own code

`kotlin/app-core.patch` puts C into the `core` module (not applied here). It was run on the JVM with the data set that `dev` uses now (`8123ab5`); all tables above come from the data set before it (`6a90bce`), and Python gives the same answers with both.

- The app's segmenter cuts all 2,853 test sentences (sets a to e) exactly like the Python version, so the comparison above does describe the app.
- C picks the same entry as Python for all but 4 of 48,473 words. Those 4 are in rows that hold several sentences: the app asks sentence by sentence, Python took the row as a whole.
- The module's own 165 tests give the same result with and without the patch. 9 fail in both cases in our environment. A first version broke a tenth: 行 on its own became háng. A word without a sentence therefore keeps today's choice.
- Longer input hurts. With test sentences joined in threes, wrong readings among the marked words rise from 278 to 313 of 5,109, in twenties to 347. The joined sentences do not belong together, so real paragraphs may do better.
- The Kotlin network takes 1.3 ms per 100 characters on our server over all test sets, plus about 0.16 s once to load.

## What helped C and what did not

Held-out rows: 1,344 training sentences (31,170 characters) that none of the compared models learned from.

| Step | Teacher, errors | Best small model, errors |
|---|---|---|
| First labels only | 133 to 137 | 161 |
| Simplified text with known readings added | 131 | - |
| Label package 1 | 128 | - |
| Package 2 | 101 | 133 (chosen model) |
| Package 3 | 98 | 124 and 141 |

- **Helped:** labels for hard sentences, more raw text searched for doubtful words, longer training, a wider convolution, and sentences converted from Traditional to Simplified, where the original character gives the answer (髮 is fà, 發 is fā). Without the last step every model read 发 as fā even for hair.
- **Did not help:** a larger small model, averaging several teachers, and package 3 for the small model. On the rows held back from the packages (148,230 characters) the last five models lie between 1,713 and 1,768 errors. The recipe has levelled off.
- **Uniform spelling** (reading 著陆 as 着陆 when the mix is not in the dictionary) changes at most a few errors in either direction, for every system. It may still help to find the word when it is tapped; that was not measured.
- **Two readings as target** where two labellers differed: only 187 words, no visible effect.

## Remaining errors of C

"Right reading, read as": hard set 数 shǔ as shù (7), 好 hào as hǎo (5), 为 wèi as wéi (5), 落 lào as luò (4). Books 钉 dìng as dīng (2), 了 liǎo as le (2), 喝 hē as hè (2), 结果 jiēguǒ as jiéguǒ (2), the rest single cases. Lessons 那 (13), 好 hāo as hǎo (4), 地 de as dì (4).

Names are not solved. C finds only names that are dictionary words: 21.5% on set c. B with name edges finds 56.0%, but only 59% of what it marks is a name.

## What is measured and what is judged

- **Measured against human pinyin:** the lesson rows only. They have 38 rare readings.
- **Measured against model labels:** sets a to e. Two Sonnet labellers agreed on 98 to 100% of the marked words; an agent of the same family decided the rest.
- **Judged by a model only:** the fair score and the whole-book check.
- **Measured directly:** sizes, and times in Python and Java on a server.

## Choices made after seeing test results

1. A's Traditional rule and leaving out B's name edges came after the first test run. The held-out rows support both.
2. The test sets were looked at with four models of C (`neural/looks.txt`). Each was chosen on held-out rows. After the second look I added the package labels, the pasted-text sets and the converted Simplified text. The numbers above are from the last look. The one before it, with a very similar model, gave the same picture (hard set 146, books 24 and 26, pasted text 11 and 90).
3. The two held-out sets disagreed on the last five models. I took the lowest sum (133 + 1,718).

## Next steps

1. Build C into the app: `kotlin/README.md`. The code exists and is tested on the JVM; what is missing is the build step for the data, a run on Android, iOS and the web, and the time on the reference phone.
2. Have a native reader check about 200 test rows, first those marked `adj` and the 45 in `labels/accept.json`.
3. More labels can be added later without changing the app code, because only the file changes. Expect small gains.
4. Treat names as a separate step that looks at the whole book.

## Rebuild

`SZ_DATA` is the unpacked data set, `SZ_WORK` a work folder.

```
python3 compare.py; python3 fair.py; python3 taplist.py     # all test tables, about two minutes
python3 fit.py final                                        # A and B (needs train_b.c compiled, labels/cpp_rows.py)
python3 neural/teacher.py ...; neural/soft.py; neural/prep.py; neural/student.py; neural/export_c.py   # C; usage in each file
```

The chosen model: `student.py z1 data=d5 d=128 layers=4 k=7 hide=.03 lr=3e-3 epochs=13`, taught by a teacher trained on packages 1 and 2. The raw text (Wikipedia, Wikisource, Wikinews, Wikibooks, Wikivoyage, Project Gutenberg, chats under Apache-2.0) is not in git.

## 2 January 2027: n12 replaces g1 in the app

Trained in `shenzhen-word-choice` (round 7 there) on far more text, chosen for what the small model finds hard. It has the same size but another design: after
the same reading of all characters, each word with a choice looks at the sentence three times. Held-out rows with corrected labels, as that repository scores them:

| Model | Errors, small set | Errors, large set |
|---|---|---|
| m1 (close to g1) | 84 | 2,128 |
| n12 | 61 | 1,943 |

- **How sure it is:** its scores are divided by 1.1 (12,258 held-out words, lowest log loss). 99% or more: 99.6% right; 90 to 99%: 95.3%; 70 to 90%: 84.4%; below: 59.6%.
- **The app's calculation** gives the entries of the original PyTorch model for 48,473 words in 2,853 sentences (`WordChoiceTest`). In the first 1,500 of them 298 words
  get a `?`, 530 before. It takes about 2.8 ms per 100 characters on the Mac's JVM, 2.5 before.
- `scorer_c.py` and `export_app.py` know the design of g1 only; the test sentences came from the original model.

## 2 January 2027, evening: n16 replaces n12 in the app

Same design and size, trained on the labels of package 10 as well. Measurements by `shenzhen-word-choice` (`export/n16/README.md` there). Held-out rows, scored again with corrected
labels: 72 errors on the small set and 2,205 on the large one, n12 61 and 2,245: a likely small gain, not a proven one. On the test texts, looked at once, against the model the app
had before n12: ordinary pasted text 3 errors instead of 13, hard pasted text 60 instead of 80, hard readings 113 instead of 139, books of the 1920s to 1940s 91 instead of 144.

- **How sure it is:** its scores are divided by 1.3. 90 to 99%: 97.9% right in ordinary sentences, 94.0% in hard ones; 99% or more: 99.8% and 99.5%. n12 was too sure of itself in hard sentences.
- **To credit** besides the texts above: Wikiquote, Wikiversity (CC BY-SA), Tatoeba (CC BY 2.0 FR), the CPP rows of g2pM (Apache-2.0).
