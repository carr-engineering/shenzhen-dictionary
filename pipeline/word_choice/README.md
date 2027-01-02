# Context-aware segmentation and entry choice: findings and proposals

**Proposals A and B have since been built and compared: see `RESULTS.md`. The labels are in `labels/`.**

Labels: **[V]** = I read it at the source or measured it. **[I]** = my inference or estimate. **[?]** = not found.
The measuring scripts are in `pipeline/word_choice/`.

Written by a research agent on 2026-12-26; not a decision yet. Checked again afterwards: the licences of g2pC, g2pM, g2pW,
LAC and MiniRBT, and that CVTE-poly and CLUENER state none.

**Added: the voice against the app** (`voice.py`; 31,837 characters of the lesson sentences, before any fix)

| | Wrong readings | Main causes |
|---|---|---|
| NeuTTS's own readings | 148 (0.46%) | 谁 shuí for shéi 24 (both correct), 地 19, 得 děi 19, 那 11, 片 10, 长 6, 教 6, 了 liǎo 6, 还 5 |
| The app's readings | 87 (0.27%) | 只 23, 得 děi 19, 那 11 |

The app is right in 95 places where the voice is wrong, and the voice in 34 where the app is wrong.

**Short version**
- Today's reading errors are few per character, but they fall on the words people notice.
- The current language model cannot fix them. All entries with one written form share one word id.
- `只` is a plain data-order bug that can be fixed now.
- I recommend a learned scorer on the existing lattice. A tiny neural encoder follows only if the scorer misses its gate.
- No public package gives constrained segmentation, entry choice and names together at our size.

## 1. What the measurements say

I ported today's lattice (bigrams, penalty 1.0, same entry choice) to Python and ran it on `mandarin.db` and `mandarin-lm.db`. I did not compare the port with the Kotlin output line by line.

**Dictionary [V]** (120,679 all-Hanzi simplified forms)

| Written forms | Count |
|---|---|
| With more than one entry | 3,131 |
| With more than one reading | 1,251 (938 single characters, 313 longer) |
| Several entries, all with the same reading | 1,880 (only meaning can separate them) |
| More than one reading, rank ≤ 1,000 / 5,000 / 20,000 | 105 / 288 / 604 |

**Running text [V]**

| Text | Characters | Segments with >1 entry | Segments with >1 common reading | Characters on those readings |
|---|---|---|---|---|
| 呼蘭河傳 | 84,717 | 40.2% | 28.8% | 22.9% |
| 一件小事 | 886 | 36.1% | 24.2% | 18.6% |
| 落花生 | 484 | 36.5% | 27.2% | 20.7% |
| Example sentences | 366,329 | 32.7% | 21.4% | 15.2% |

- Much of this is harmless (的, 了, 吗, 这).
- In the novel and the example sentences, 40 forms cover about 85% of the mentions.

**Accuracy today [V]**

I used the pinyin of the pinned grammar lessons as gold: 2,423 sentences, 32,124 characters, mostly one publisher.
- **Reading per character: 99.72%** (89 errors). This accepts neutral-tone differences and ignores 一/不 tone change. With strict neutral tones it is 98.54%.
- **That average misleads.** Where the reading was not the form's usual one, only **7 of 38** were right. 得 děi scored 0/19 and 还 huán 0/3.
- **Few causes.** 只 zhī→zhǐ gave 23 errors and 得 de→děi 19. Another 13 are the colloquial nèi for 那, which is not really an error.
- **Entry choice:** 96.6% exact entry on forms with several entries. The gold entries were derived automatically.
- **Segmentation is already good here.** Only 15 of 22,016 segments cross a pinyin word edge (e.g. 中[文书], 九[点开]会); jieba's spans cross 39 of 19,995. Against pinyin spacing, precision is 93.7% and recall 89.6%, but spacing is not our word standard.

**The novel is harder in kind [I]**
- I judged about 8 random contexts for each of about 37 forms and extrapolated: roughly 210 wrong readings, or **one per 400 characters**. At four characters a second that is about one every 100 seconds of listening.
- This is one judge, a small sample and not every form, so treat it as a rough lower bound.
- Main sources: 只 ≈44, 長 ≈40, 得 ≈38, 地 ≈21, 倒 ≈13, 種 ≈10. 覺, 當, 重, 轉, 數 and 更 also fail.

**Three structural causes [V]**
1. Homographs share one language-model word id (checked for 地, 得, 還, 長, 种, 了). No bigram can choose between them.
2. **只 always becomes zhī**, because 秖 and 隻 outrank 只 zhǐ in the primary-reading order.
   - Putting zhǐ first cuts lesson errors from 89 to 73, but breaks 7 correct measure-word uses (一只猫).
   - A "number, 这, 那, 几 or 每 before 只" rule should keep those. I have not tested it.
3. Traditional text is often given an entry with a different Traditional form: 1,154 of 64,704 segments, 957 of them 着→著. Most sound the same, but 斗→鬥 dòu and 杆→桿 do not. The entry whose Traditional form equals the text should win.

**Names [V]:** 馮|歪嘴|子, 张|小|丽, 达|西, 任|盈|盈, 仇|和平. 82 characters have a proper-noun reading that differs from the default one (單, 仇, 任, 曾, 朴, 查, 解, 葛 and others).

## 2. Public options

| Option | Gives | Licence | Size / speed | Published accuracy | State | Constrained to our words? |
|---|---|---|---|---|---|---|
| [g2pC](https://github.com/Kyubyong/g2pC) | Segmentation + CC-CEDICT entry | Apache-2.0 | CRF 2.2 MB + 16.7 MB dictionary, needs pkuseg | 98.80% on its own test; 84.45% on CPP | Last push 2019 | Partly: pkuseg segments first, so its errors stay |
| [g2pM](https://github.com/kakaobrain/g2pM) | Pinyin only | Apache-2.0 | 477k parameters, 1.7 MB | CPP 97.31% | 2021 | Yes, by masking readings |
| [g2pW](https://github.com/GitYCC/g2pW) | Pinyin only | Apache-2.0 repo; weights' own terms [?] | ONNX zip 589 MB | [CPP 99.08%](https://arxiv.org/abs/2203.10430) | Active | Yes; teacher only |
| [pypinyin](https://github.com/mozillazg/python-pinyin) | Pinyin by phrase table | MIT | Tables | CPP 86.13% (v0.36) | Active | No context |
| [jieba](https://github.com/fxsjy/jieba) | Segmentation | MIT | Tables | [81.6% average F1](https://github.com/lancopku/pkuseg-python) | 2024 | Own word list |
| [pkuseg](https://github.com/lancopku/pkuseg-python) | Segmentation, part of speech | MIT | Size [?] | 91.3% average F1 (own table) | 2022 | No |
| [THULAC](https://github.com/thunlp/THULAC-Python) | Segmentation, part of speech | MIT file; README asks commercial users to contact them | 1.3 MB/s segmentation only | 97.3% on CTB5 | 2022 | No |
| [LAC](https://github.com/baidu/lac) | Segmentation, part of speech, names | Apache-2.0 | **2 MB mobile model, 200 sentences/s on a cheap phone** | F1 > 0.91; names > 0.85 | 2021 | User dictionary only |
| [LTP](https://github.com/HIT-SCIR/ltp) | Segmentation, part of speech, names | Free for research, paid for commercial use; no licence on weights | Tiny 36 MB | Legacy 97.9% | Active | No |
| [HanLP](https://github.com/hankcs/HanLP) | Segmentation, names, more | Code Apache-2.0, **models CC BY-NC-SA 4.0** | Not checked | Small 96.7–97.3% | Active | Not checked |
| [CKIP](https://github.com/ckiplab/ckip-transformers) | Traditional segmentation, names | **GPL-3.0** (weights too) | 16–46 MB | Not checked | 2023 | No |
| [PaddleSpeech](https://github.com/PaddlePaddle/PaddleSpeech) | jieba + pypinyin / g2pM / g2pW | Apache-2.0 | As its parts | – | Active | No |
| [MiniRBT-H256](https://github.com/iflytek/MiniRBT) | Encoder to fine-tune | Apache-2.0 | 10.4M parameters, 41.5 MB float | – | 2025 | With our decoder |

- On CPP, always taking the commonest reading scores 92.08%, BERT 97.85%. CPP limits common readings on purpose, so these numbers do not compare with our 99.7%.
- [A follow-up paper](https://www.isca-archive.org/interspeech_2023/zhang23h_interspeech.pdf) lists 70 wrong labels in the CPP test set and removes 1,319 test sentences whose target is not a polyphone. It also reports 98.6–98.8% with an 18M-parameter model on its cleaned set.

## 3. Data

| Source | Content | Licence | Train and ship weights? |
|---|---|---|---|
| Our grammar lessons | 2,423 sentences with pinyin | Mostly CC BY-NC-SA 3.0 | Keep as **test** data |
| [CPP](https://github.com/kakaobrain/g2pM) | 99,264 sentences, 623 polyphones, two annotators | Apache-2.0 repo; text from Wikipedia | Yes, with credit; use corrected labels |
| [CVTE-poly](https://github.com/NewZsh/polyphone) | 845,254 sentences crawled from Baidu Baike | **None stated** | No |
| [AISHELL-3](https://openslr.org/93/) | 88,035 utterances with pinyin | Apache-2.0 | Yes; tone changes in the labels need checking |
| Wiktionary examples | Default readings overridden by hand, e.g. 長{zhǎng}大 (seen in the page source) | CC BY-SA (not re-checked) | Yes; count [?] |
| [Tatoeba](https://tatoeba.org/en/downloads) | 37,310 Mandarin sentences already in our pack | CC BY 2.0 FR | Yes, as raw text |
| Wikipedia, Wikisource, public-domain fiction | Raw text | CC BY-SA / public domain | Yes, with credit |
| OpenSubtitles (already on disk) | 443 MB of raw text | Unclear rights in the subtitles | Already used for counts; owner's decision |
| [UD Chinese GSD / GSDSimp](https://github.com/UniversalDependencies/UD_Chinese-GSDSimp) | 4,997 sentences, segmentation and part of speech | CC BY-SA 4.0 | Yes |
| [SIGHAN 2005](http://sighan.cs.uchicago.edu/bakeoff2005/) | Segmentation | "Available for research use" | Do not ship weights |
| CTB, OntoNotes | Segmentation, names | LDC, paid (from memory) | No |
| MSRA names | People, places, organisations | [Licence unknown](https://huggingface.co/datasets/levow/msra_ner) | Avoid |
| [CLUENER](https://github.com/CLUEbenchmark/CLUENER2020), [Weibo](https://github.com/hltcoe/golden-horse) names | 10,748 training sentences / social media | None in the CLUENER repo / own data terms, not read | Measuring only, after reading terms |
| [Chinese-Names-Corpus](https://github.com/wainshine/Chinese-Names-Corpus) | 1.2M names, plus transliterated ones | Apache-2.0; origin of names unclear | Yes, as counts of name characters |
| Our 20,312 proper-noun entries | Names with readings | CC BY-SA | Yes |
| [HKCanCor](https://github.com/fcbond/hkcancor) | About 230k Cantonese words | CC BY 4.0 | Yes |
| [Cantonese polyphones](https://huggingface.co/datasets/Naozumi0512/g2p-Cantonese_zoengjyutgaai-saamgwokjinji) | 29,889 sentences | CC0 on the card | Yes |

**Automatic labels**
- g2pW gives a reading. A large language model picks among *our entry ids* and marks names.
- Keep a label only when they agree, or when only one entry has that reading. People look at the disagreements.
- **Cost [I]:** 200,000 sentences at 300 input and 100 output tokens each, at the batch price (half): about $160 with Claude Sonnet 5.6, $320 with Claude Opus 5.6, $8 with Claude Haiku 5.5. Thinking tokens can multiply this.
- [Anthropic's terms](https://www.anthropic.com/legal/commercial-terms) forbid training *competing* AI models on outputs. A word segmenter does not look like one to me, but that is the owner's call.

**Mapping other segmentation standards to our words**
- Never train on their boundaries directly. Project them onto our lattice.
- A corpus edge that no dictionary word crosses is a firm constraint.
- A corpus word we lack becomes the best path of our words inside it.
- A longer dictionary word that covers several corpus words stays unlabelled.

## 4. Proposals

In all four, every edge is a dictionary entry, an unknown character or a marked name span, so output is always a path through our entries. A forward–backward pass over the lattice gives each position a ranked list with scores. All sizes and speeds here are **[I]**.

### A. Data fixes plus entry-level tables
- **How:** fix the 只 order and the Traditional-form preference. Give homographs their own ids. Add P(entry | form, previous word) and P(entry | form, next word), for ambiguous forms only.
- **Names:** a surname list with surname readings, plus a "surname + 1–2 characters" edge.
- **Cost:** 0.1–0.5 MB and almost no time, since it is a few lookups per ambiguous edge. Counting takes minutes on the Mac.
- **Brings:** 只, 还书, much of 得去 and 地. Weak on 长得很长 and anything beyond the neighbouring word.
- **Risk:** low.

### B. Learned scorer on lattice edges (averaged perceptron or CRF)
- **How:** each edge gets the sum of small integer weights, on top of today's bigram score. Features:
  - entry with the previous and next word, and with the characters one and two places away;
  - word class, position after 得/地/了, numerals, and whether the whole form matches.
- **Names:** name edges use surname, given-name and transliteration character weights, titles (先生, 說), and whether the string recurs in the book.
- **Cost:** 1–2 MB hashed 8-bit weights; g2pC's comparable CRF is 2.2 MB. About 1–3 ms per 100 characters in shared Kotlin. Integer sums give the same result on every platform, with no runtime to load on Web.
- **Training:** 50,000–200,000 labelled sentences, minutes to an hour on the Mac, no GPU.
- **Brings:** all four uses at once, including tap order and search order.
- **Risks:** quality depends on the labels, and context is limited to a few words. g2pC's CPP score warns that a badly trained CRF can lose to the commonest reading.

### C. Tiny character encoder plus the same lattice
- **How:** 2–3 small convolution layers or a small GRU produce a vector per character. It scores word edges, name spans and entries. Each ambiguous entry has a learned vector, started from its gloss for rare entries.
- **Cost:** 1–2 MB in int8. At 50–60k multiplications per character, plain Kotlin needs about 5–12 ms per 100 characters. **That takes much of the 15 ms p50 budget (`PERF-050`)**, so it should refine the result after the first draw. ONNX Runtime would be faster on phones, but on Web its runtime is 14.9 MB.
- **Same result everywhere:** only with our own integer inference.
- **Training:** hours to a night on the Mac. A rented GPU for a few hours mainly allows more trials.
- **Evidence:** g2pM reaches 97.31% on CPP with 477k parameters, and LAC's 2 MB model ran 200 sentences/s on a phone.
- **Brings:** better rare readings and names from wider context. **Risk:** more code and harder debugging.

### D. Distilled BERT
- **How:** MiniRBT-class encoder with the same decoder.
- **Cost:** at least 10 MB in int8 and about 20–50 ms per 100 characters on a phone, slower on Web. It breaks the text budget. Fine-tuning is where a rented GPU for some hours really helps.
- **Verdict:** use it as an offline teacher for B or C. Do not ship it.

**Cantonese**
- 2,477 forms have several readings, 2,439 of them single characters. The decoder and features carry over.
- It needs its own labels: HKCanCor, the CC0 set and [ToJyutping](https://github.com/CanCLID/ToJyutping) (BSD-2, claims 99%) as one teacher. Do it after Mandarin passes its gate.

## 5. Recommendation

**Do the data fixes of A now, then build B. Train C on the same labels only if B misses the gate.** B gives most of the gain at the least size, stays in shared Kotlin and leaves today's lattice as the fallback. Published results favour neural models on rare readings, so C should stay open.

**First step, to be judged within a few days**
1. Build the test set.
2. Fix 只 and the Traditional-form choice.
3. Label about 20,000 sentences, weighted towards the 100 forms that cause most errors.
4. Train B in Python and compare. No app work until it passes.

**Test set** (never used for training)

| Part | Size | Labels |
|---|---|---|
| Lesson sentences | 2,423 | Exists; repair the 那 and neutral-tone cases |
| Hard readings | About 1,000: 50 forms × 20, at least 5 per real reading | Two models propose, a native reader decides |
| Book text, Simplified and Traditional | About 500 sentences, several authors | Full words, entries and names; native reader |
| Names | About 300 sentences: Chinese, transliterated, place names | Same |

Have two people label 10% to learn how far humans agree.

**Measures:** reading accuracy per character, accuracy **averaged per reading** (so rare ones count), entry accuracy on ambiguous forms, segmentation F1 against our words, name recall and precision, ms per 100 characters on the reference phone, and size.

**Baselines:** today's app, today plus the data fixes, commonest reading, pypinyin, g2pC, g2pM, g2pW. I ran only today's app, the 只 fix and jieba's spans, because the others needed downloads.

**Suggested gate:** at least half of today's real reading errors gone on books, rare readings from about 18% to at least 80%, no loss on common readings, segmentation no worse, ≤ 3 ms per 100 characters, ≤ 2 MB.

## 6. Questions for the owner
1. Who is the native reader for about 1,800 sentences? The result cannot be trusted without one.
2. May a paid model label the text, within what budget, and is the terms clause above acceptable?
3. May weights be trained on non-commercial or share-alike text and released under a matching licence? May subtitles be used beyond counts?
4. May the baseline packages and the 589 MB g2pW teacher be downloaded? Only about 7 GB of disk is free, so the rented server may be the better place.
5. Should 那 be nà only, and should neutral tones follow the mainland standard in the voice?
6. Is a name one tappable unit, or its characters with a "name" mark? The dictionary has no entry to open for it.
7. Is 1–2 MB acceptable in the language-model file (budget ≤ 4 MB per mode, but the Mandarin file is already 14 MB)?
