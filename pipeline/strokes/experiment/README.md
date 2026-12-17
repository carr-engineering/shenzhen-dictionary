# Can we derive a character's stroke order from its parts?

**Use the rules to draft animations for review. Keep automatic publication off.** Component scheduling worked extremely well when the parts were known. Choosing the correct regional forms, identifying missing parts and fitting the artwork remain separate problems. None of the experimental records are inputs to the app build.

This report covers the 17 December 2026 snapshot. [Machine-readable results](results.json) include the input SHA-256 digests. The script writes detailed results under `pipeline/out/stroke-experiment/`, outside the publisher.

## What was tested

- The base animator contains 9,574 records. The [Cantonese recipes](../characters.tsv) add 33. Six other rows reference existing records. We tested all **9,607** records, including radicals and records with no usable decomposition.
- We divided the base by the first byte of SHA-256 of the UTF-8 character. Values below 51 formed a **1,948-character holdout**. Only the remaining 7,626 records supplied templates in that test. The all-record run used the base, excluding the individual target as a donor and from prototype statistics. Hand-built additions were never donors for either library benchmark. Related characters may still share components.
- We used the development split to refine the rules. Version 4 was the first complete evaluation. Version 5 includes layout adjustments after looking at external examples. The last iteration is exploratory. The order results were unchanged.
- The prediction uses a spatial [BabelStone IDS](https://www.babelstone.co.uk/CJK/IDS.TXT) tree, preferring a parseable mainland sequence, then the first available decomposition. It uses Unihan's simplified-variant relation as a rough signal for selecting traditional donors. It never consumes the target's paths, stroke count, Rime sequence or component membership to generate a plan. A separate controlled test explicitly supplies component sizes.
- Each part inherits its donor's internal stroke order and direction. Repeated occurrences have distinct IDs. Rules can split a frame around its contents, e.g. 囗 in 國, or delay 辶 as in 道. They do not recover the internal order of an unseen primitive. Unsupported overlays, transformations, cycles and missing donors lead to abstention.

### Results by iteration

All rows use the same target sets. Counts below are cumulative successes, with abstentions included in the denominators.

| Version and change | Plans / 9,607 | Correct count | Order aligned | Aligned and close | Holdout aligned / 1,948 |
|---|---:|---:|---:|---:|---:|
| 0 · Spatial traversal and standalone donors | 8,438 | 8,270 | 7,801 | 475 | 876 |
| 1 · Delay or split enclosing components | 8,438 | 8,270 | 8,001 | 494 | 909 |
| 2 · Reuse parts observed in the same position | 8,438 | 8,275 | 8,118 | 772 | 1,559 |
| 3 · Normalize aliases, distinguish variants, split 丁, 弋 and related frames, reuse native boxes | 8,894 | 8,789 | 8,630 | 4,914 | 1,671 |
| 4 · Borrow frame and cavity together, adjust spacing | 8,893 | 8,788 | 8,663 | 5,375 | 1,678 |
| 5 · Protect unequal repeats and dense interiors | 8,893 | 8,788 | 8,663 | 5,378 | 1,678 |

**Controlled scheduling.** For 7,458 records the top-level spatial labels exactly match the library's component occurrences and every stroke has an assignment. We gave the scheduler the number of strokes in each component, then compared its complete occurrence sequence with the stored one. Results rose from 7,275 to **7,455 / 7,458 (99.96%)**. 啟, 戊 and 齑 still differed. Holdout performance was 1,487 / 1,489. This test cannot detect a mistake inside a component and excludes 2,149 records.

**Order alignment.** After prediction we sort the target centerlines by coordinates to hide their original order. For equal counts, we sample each directed line at seven points equally spaced by arc length. SciPy's minimum-cost one-to-one assignment pairs strokes by mean point distance. We restore the original indices and count a success only when the entire permutation is correct. This is a proxy. Similar strokes can be confused, and a distorted drawing can retain the right permutation.

**Geometry.** The provisional “close” limit is a mean matched distance of 50 on a 1,024-unit canvas. It is a diagnostic chosen for this experiment. It has no calibrated relationship to expert acceptance. In the holdout 1,678 / 1,948 aligned (86.14%), or 96.83% among the 1,733 plans the engine attempted. Tightening the distance limit to 25 leaves 140, using 50 leaves **998**, and relaxing it to 75 leaves 1,397. We have no automatic guarantee about stroke thickness, collisions, clipping or legibility.

**Reference codes.** After synthesis we annotate donor strokes with their [Rime five-class codes](https://github.com/rime/rime-stroke/blob/f82e1d854e8bed022a743e6bbdeb798b6193ce07/stroke.dict.yaml). We select among equal-length donor variants by a simple direction and bend heuristic. The assembled sequence is compared against all codes for the target. The generator never sees that answer. This checks consistency within Rime. It cannot distinguish two consecutive strokes of the same class, and the donor annotations can be wrong. The classes are horizontal or rising, vertical or vertical hook, left-falling, dot or right-falling, and turn.

In the holdout, 1,639 codes matched, yet 41 of those failed the count or order test. Only **952 / 1,948** passed all three checks (aligned, close, code). Across the library, 5,132 / 9,607 passed all three. For example, the engine gives 佢 six strokes. Both [six](https://github.com/rime/rime-stroke/blob/f82e1d854e8bed022a743e6bbdeb798b6193ce07/stroke.dict.yaml#L78865) and [seven](https://github.com/rime/rime-stroke/blob/f82e1d854e8bed022a743e6bbdeb798b6193ce07/stroke.dict.yaml#L6960) exist in Rime. The app deliberately uses seven. The tool abstained on 冇 because a nested part requires an overlay. 喺 aligned but its projected code differed.

## Dictionary dry run

We queried distinct traditional and simplified headwords in the built Mandarin and Cantonese entry tables, using the app pipeline's Han range filter. This counts unique characters, excluding examples, definitions and pronunciation text. Of the 9,607 library records, 56 are outside that headword set.

| Scope | Unique Hanzi | Already covered | Missing | Plans possible | Match any Rime code | Also match first Unihan count |
|---|---:|---:|---:|---:|---:|---:|
| Single-character headwords | 24,172 | 9,551 | 14,621 | 13,958 | 13,061 | 11,720 |
| All headwords | 24,175 | 9,551 | 14,624 | 13,960 | 13,063 | 11,722 |

Of 13,936 plans with comparable codes, 13,063 (93.74%) match some variant. Only 8,192 (58.78%) match the first listed variant. Rime's file order is not a locale policy. 1,545 plans disagree with the first Unihan count. Among 664 abstentions, 314 lack parts and 254 involve overlays. These figures measure coverage and agreement only. There is no known animation to score geometry against for these gaps.

### Biáng and other external checks

The supplied [Wikimedia GIF](https://commons.wikimedia.org/wiki/File%3ABi%C3%A1ng-order%28complete%29.gif) shows traditional 𰻞. The author describes one Shaanxi mnemonic. We decoded its 360 frames, skipped the title, and detected 57 stroke endings from holds of at least 200 ms, recording the new black pixels at each step. We manually identified the component runs, inspected the first two strokes of 長 and 馬, and checked all eleven run boundaries against the frame data. This is a transcription check, not pixel recognition of every individual stroke.

| 𰻞 source | Strokes | Component sequence |
|---|---:|---|
| Automatic | 57 | 穴 月 幺 言 幺 長 馬 長 刂 心 辶 |
| Wikimedia | 57 | 穴 言 幺 幺 長 長 馬 心 月 刂 辶 |
| [Rime](https://github.com/rime/rime-stroke/blob/f82e1d854e8bed022a743e6bbdeb798b6193ce07/stroke.dict.yaml#L158698-L158700) | 57 | 穴 言 幺 幺 馬 長 長 月 刂 心 辶 |

The first divergence from Wikimedia is stroke 6. Only eight absolute positions have the same component occurrence and local stroke index, the opening 穴 and closing 辶. The reference-guided preview also switches 長 and 馬 to vertical-first. [漢語國學 for 𰻞](https://www.hanyuguoxue.com/zidian/zi-200414) gives a 58-digit sequence with an extra dot in the final 辶. The blind prediction differs from all three references.

For [simplified 𰻝](https://www.hanyuguoxue.com/zidian/zi-200413), the automatic 42-stroke code matches the displayed sequence exactly. The page headline and Unihan report 43. Rime has a different 42-stroke sequence. We have no simplified animation verified by that GIF. Both Rime-guided examples match their chosen codes by construction. We exclude guided examples from every prediction score.

Nine other missing characters matched a Rime variant. Seven also matched the stroke codes published by 漢語國學, namely [龘](https://www.hanyuguoxue.com/zidian/zi-40856), [麤](https://www.hanyuguoxue.com/zidian/zi-40612), [犇](https://www.hanyuguoxue.com/zidian/zi-29319), [囍](https://www.hanyuguoxue.com/zidian/zi-22221), [𡃁](https://www.hanyuguoxue.com/zidian/zi-135361), [𨋢](https://www.hanyuguoxue.com/zidian/zi-164578) and [燚](https://www.hanyuguoxue.com/zidian/zi-29146). [靐](https://www.hanyuguoxue.com/zidian/zi-38736) and [齉](https://www.hanyuguoxue.com/zidian/zi-40777) differed. These are selected examples, not a random sample. The two code sources may share data.

## Reproduce or inspect

Use the animator checkout pinned by [ci/deps.lock](../../../ci/deps.lock) at `ac4a4058c06b76600b0add5cd7562a3c58bc574d`. The script reads the archived fixture directly so local component overlays cannot change the experiment. Have the [pack sources](../../packs/build_packs.py) cached in `pipeline/sources/packs/` and the two built entry databases in `pipeline/out/`. Compare input hashes with [results.json](results.json) because live datasets change. Run from the repository root.

```sh
mkdir -p work/order
curl -fLsS 'https://raw.githubusercontent.com/rime/rime-stroke/f82e1d854e8bed022a743e6bbdeb798b6193ce07/stroke.dict.yaml' -o work/order/pinned.yaml
curl -fLsS 'https://upload.wikimedia.org/wikipedia/commons/8/8a/Bi%C3%A1ng-order%28complete%29.gif' -o work/order/biang.gif

uv run --python 3.14 pipeline/strokes/experiment/benchmark.py --inspect 佢冇喺𰻞𰻝
uv run --python 3.14 pipeline/strokes/experiment/benchmark.py --rime work/order/pinned.yaml --gif work/order/biang.gif
uv run --python 3.14 --with numpy==2.5.5 --with scipy==1.18.1 --with pillow==13.0.0 python -m unittest discover -s pipeline/strokes/experiment
```

- Use `--animator PATH` for a different checkout location. Use `--dev` for development, `--versions 5` for only the latest benchmark. Omit `--gif` for just the library benchmarks.
- `--inspect` needs neither Rime nor the GIF. It returns JSON lines. Each order pair identifies a part occurrence and its local stroke. Each part maps local strokes to zero-based donor indices. Bounds are left, right, top, bottom in screen coordinates. Unsupported cases carry a reason.
- Open `pipeline/out/stroke-experiment/preview.html` to compare Rules, Rime and Commons. All 14 examples pass the actual HZB1 encoder, decoder and validation checks. Keep the accompanying notices. The review samples contain drawing and component data without independently verified radical flags.
- Examine `heldout-5.tsv`, `all-5.tsv`, `missing.tsv`, `comparisons.tsv` and `gif.tsv` for individual results. Empty cells indicate unavailable checks. The script never stages a build or replaces production data.

## Source and licensing boundaries for extraction

Keep the standalone [engine](engine.py) separate from data adapters and review fixtures. The engine needs only Python's standard library. For a future LGPL project, preserve upstream notices, offer corresponding source and regeneration steps, and retain separate terms for each input and output. This experiment does not change the repository license.

| Resource | Use and redistribution considerations |
|---|---|
| [Animator](https://github.com/carr-engineering/shenzhen-hanzi-animator-kmp/tree/ac4a4058c06b76600b0add5cd7562a3c58bc574d) | MIT implementation, fixture and HZB1 codec. Its NOTICE distinguishes the component and drawing licenses. |
| [hanzi-writer-data](https://github.com/chanind/hanzi-writer-data/tree/68d10a4b21150cae5e1ebbd223eed289cf32d90c) | Stroke geometry, order and medians derived from Arphic fonts via Make Me a Hanzi. Preserve the [Arphic Public License](https://github.com/chanind/hanzi-writer-data/blob/68d10a4b21150cae5e1ebbd223eed289cf32d90c/ARPHICPL.TXT) and dated modifications for adapted artwork. |
| [Make Me a Hanzi COPYING](https://github.com/skishore/makemeahanzi/blob/618dbab8a8ddefb958763c8b4afbaa741a4460de/COPYING) | Component occurrence and membership from dictionary.txt under LGPL-3.0-or-later. Its graphics have separate terms. |
| [BabelStone IDS](https://www.babelstone.co.uk/CJK/IDS.TXT) and [Unihan](https://www.unicode.org/reports/tr38/) | Andrew West's 2025-06-27 Unicode 16 IDS header waives presentation claims. Unihan 18 supplies kSimplifiedVariant and kTotalStrokes. Preserve [Unicode notices](https://www.unicode.org/license.txt). |
| [Rime Stroke](https://github.com/rime/rime-stroke/tree/f82e1d854e8bed022a743e6bbdeb798b6193ce07) | Comparison data only. Pinned [LGPL v3 license](https://github.com/rime/rime-stroke/blob/f82e1d854e8bed022a743e6bbdeb798b6193ce07/LICENSE). Its header credits CNS11643, the Peking University forum and Song Tian. Keep the raw dictionary external. |
| [Taiwan Ministry of Education](https://stroke-order.learningweb.moe.edu.tw/page.jsp?ID=46&la=1) and [mainland stroke order standard](https://www.moe.gov.cn/jyb_sjzl/ziliao/A19/202103/W020210318300204215237.pdf) | Rule references. The implementation uses a subset and empirical corrections. Neither standard establishes a single global order for all variants. |
| Wikimedia and 漢語國學 linked above | Nman7 and FanNihongo's GIF is marked public domain. The GIF and website artwork are excluded from the generated assets. Keep factual comparison fixtures separate from licensed animation data. |
| Mandarin and Cantonese SQLite databases | Only used locally to enumerate targets. No dictionary text is needed by the engine. Review dictionary terms separately before exporting headword inventories. |

The next useful step is a reviewed set of region-specific component forms and layouts, with separate variant IDs for disputed characters. Evaluate a new, untouched sample from the actual gaps against expert-annotated strokes before enabling automatic publication.
