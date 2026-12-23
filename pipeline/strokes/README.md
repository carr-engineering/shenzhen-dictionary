# Cantonese stroke order

See [stroke ownership and release checks](components/README.md) for the complete dictionary dataset and the component metadata applied at packaging time.

The app now covers all 20 characters below. Six were in the animator already. The other 14 use
outlines and drawing paths from the same [hanzi-writer-data corpus](https://github.com/chanind/hanzi-writer-data/tree/68d10a4b21150cae5e1ebbd223eed289cf32d90c).
The generator also fills 16 more gaps and three simplified forms, adding **33 records** in all.

## The top 20 in this sample

I counted occurrences in the text column of [20,853 Cantonese sentences](../../refs/yue_sentences.tsv)
from [Tatoeba](https://tatoeba.org/en/downloads) (contributors, CC BY 2.0 FR). Long passages count
more than short ones. The result is a guide to written Cantonese in this sample. Everyday chat, film
dialogue or a different spelling convention would give a different order.

To screen for characters rare in standard written Mandarin, [review.py](review.py) keeps Hanzi in at
most one distinct multi-character headword in the project's [CC-CEDICT snapshot](../../refs/cedict_ts.u8)
after dropping lines marked Cantonese, (Cant.) or (dialect). It checks both scripts and counts each
traditional headword once. This includes 睇 despite 凝睇 and excludes shared characters like 係
(關係), 食 and 返. The filter is a proxy. A character may have a literary, regional or unrelated
Mandarin use, such as 咩 for a sheep's bleat or 唔 as an interjection. Counts include all uses.
The glosses give a common Cantonese use and one reading. See [CC-Canto](../../refs/cccanto-webdist.txt)
and [BYU's vernacular comparisons](https://colloquialcantonese.byu.edu/spoken-character-units/).

Sequences link to 漢典 except for the seven-stroke 佢, which links to Rime. Read the digits left to right.
**1** is horizontal or rising, **2** vertical or vertical hook, **3** left-falling,
**4** dot or right-falling, **5** a turn. Each digit is one stroke. These five classes group
several shapes together. The actual paths, turns, hooks and directions are visible in the
interactive preview. Orders follow the cited forms and may differ from Hong Kong school variants.

| Rank | Hanzi | Jyutping | Use | Occurrences | Strokes | Order and source | Animation |
|---:|---|---|---|---:|---:|---|---|
| 1 | 嘅 | ge3 | possessive or attributive marker | 64,343 | 12 | [`251511541535`](https://zdic.net/hant/嘅) | Existing |
| 2 | 佢 | keoi5 | he, she, it | 26,669 | 7 | [`3212511`](https://github.com/rime/rime-stroke/blob/f82e1d854e8bed022a743e6bbdeb798b6193ce07/stroke.dict.yaml#L6960) | Added |
| 3 | 喺 | hai2 | at, in | 18,938 | 12 | [`251323554234`](https://zdic.net/hant/喺) | Added |
| 4 | 哋 | dei6 | plural pronoun suffix | 14,827 | 9 | [`251121525`](https://zdic.net/hant/哋) | Added |
| 5 | 咗 | zo2 | completed action | 12,513 | 8 | [`25113121`](https://zdic.net/hant/咗) | Added |
| 6 | 唔 | m4 | negation | 12,446 | 10 | [`2511251251`](https://zdic.net/hant/唔) | Existing |
| 7 | 啲 | di1 | some, a little | 9,031 | 11 | [`25132511354`](https://zdic.net/hant/啲) | Added |
| 8 | 嚟 | lai4 | come | 5,766 | 18 | [`251312343533424134`](https://zdic.net/hant/嚟) | Added |
| 9 | 嗰 | go2 | that | 5,529 | 13 | [`2513225122511`](https://zdic.net/hant/嗰) | Added |
| 10 | 噉 | gam2 | this way, then | 4,856 | 14 | [`25151221113134`](https://zdic.net/hant/噉) | Added |
| 11 | 冇 | mou5 | do not have | 3,523 | 4 | [`1325`](https://zdic.net/hant/冇) | Added |
| 12 | 嘢 | je5 | thing | 3,371 | 14 | [`25125112115452`](https://zdic.net/hans/嘢) | Existing |
| 13 | 咁 | gam3 | so, to this extent | 2,167 | 8 | [`25112211`](https://zdic.net/hant/咁) | Added |
| 14 | 畀 | bei2 | give, let | 2,159 | 8 | [`25121132`](https://zdic.net/hant/畀) | Existing |
| 15 | 睇 | tai2 | look, watch | 2,126 | 12 | [`251114351523`](https://zdic.net/hant/睇) | Existing |
| 16 | 咩 | me1 | what, question particle | 1,247 | 9 | [`251431112`](https://zdic.net/hant/咩) | Existing |
| 17 | 諗 | nam2 | think | 1,112 | 15 | [`411125134454544`](https://zdic.net/hant/諗) | Added |
| 18 | 搵 | wan2 | look for | 972 | 13 | [`1212534125221`](https://zdic.net/hant/搵) | Added |
| 19 | 攞 | lo2 | take, get | 670 | 22 | [`1212522155444432411121`](https://zdic.net/hant/攞) | Added |
| 20 | 啱 | ngaam1 | right, suitable | 626 | 11 | [`25125213251`](https://zdic.net/hant/啱) | Added |

## Additional coverage

The first six entries below complete the 20 most frequent Hanzi missing from the pinned animator in this sample. The final three are the app’s simplified counterparts for 搵, 嗰 and 喎.

| Hanzi | Jyutping | Use | Strokes | Order and source |
|---|---|---|---:|---|
| 㗎 | gaa3 | sentence-final emphasis | 12 | [`251532511234`](https://zdic.net/hant/㗎) |
| 枱 | toi2 | table | 9 | [`123454251`](https://zdic.net/hans/枱) |
| 喎 | wo3 | reported speech particle | 11 | [`25125525251`](https://zdic.net/hant/喎) |
| 黐 | ci1 | stick to | 22 | [`3123434241344134522554`](https://zdic.net/hant/黐) |
| 嗮 | saai3 | completely | 13 | [`2512511125351`](https://zdic.net/hans/嗮) |
| 嚿 | gau6 | lump, chunk | 20 | [`25112232411121321511`](https://zdic.net/hant/嚿) |
| 揾 | wan2 | look for (simplified) | 12 | [`121251125221`](https://zdic.net/hant/揾) |
| 𠮶 | go2 | that (simplified) | 6 | [`251342`](https://zdic.net/hant/𠮶) |
| 㖞 | wo3 | reported speech (simplified) | 10 | [`2512512534`](https://zdic.net/hant/㖞) |

## Ten more missing characters

These are the next ten most frequent uncovered characters using the same screen. The counts
are small and depend on spelling and topic. For example, most instances of 孲 occur in 臊孲子.
The gloss illustrates one use of the character, and frequencies include other uses too.

| Hanzi | Jyutping | Use | Occurrences | Strokes | Order and source |
|---|---|---|---:|---:|---|
| 攰 | gui6 | tired | 44 | 6 | [`125453`](https://zdic.net/hant/攰) |
| 嘥 | saai1 | waste | 43 | 14 | [`25133221212134`](https://zdic.net/hant/嘥) |
| 咇 | bit1 | beat, as in 行咇 (patrol) | 40 | 8 | [`25145434`](https://zdic.net/hant/咇) |
| 孲 | aa1 | baby, as in 臊孲子 | 37 | 11 | [`52112155121`](https://zdic.net/hant/孲) |
| 冧 | lam3 | collapse | 31 | 10 | [`4512341234`](https://zdic.net/hant/冧) |
| 撚 | lan2 | vulgar intensifier | 31 | 15 | [`121354413444444`](https://zdic.net/hans/撚) |
| 齣 | ceot1 | classifier for films and plays | 30 | 20 | [`21213434134345235251`](https://zdic.net/hant/齣) |
| 抌 | dam2 | throw away | 28 | 7 | [`1214535`](https://zdic.net/hant/抌) |
| 掟 | deng3 | throw | 28 | 11 | [`12144512134`](https://zdic.net/hans/掟) |
| 俬 | si1 | as in 傢俬 (furniture) | 26 | 9 | [`323123454`](https://zdic.net/hant/俬) |

The `line` column of [characters.tsv](characters.tsv) identifies each selected sequence in
[Rime's pinned stroke table](https://raw.githubusercontent.com/rime/rime-stroke/f82e1d854e8bed022a743e6bbdeb798b6193ce07/stroke.dict.yaml).
Rime uses h/s/p/n/z for 1/2/3/4/5. For 佢 the supplied [筆順字典](https://www.twpen.com/)
reference matches Rime line 6960. The vertical stroke of 巨 comes fourth and its baseline comes
seventh. [漢典](https://zdic.net/hant/佢) and Rime line 78865 use a six-stroke variant with a
joined corner. The app and its decomposition pack use seven. No strokes are fetched at runtime.

## Reproduce the data

Use the animator checkout pinned in [ci/deps.lock](../../ci/deps.lock). The default location is
`../shenzhen_hanzi_animator_kmp`. The app's existing publication command prepares its source
archive if needed. Use Python 3.14 and Node 22 as in CI. Run from the dictionary root.

```sh
python3 pipeline/strokes/review.py                     # rank the candidate characters
python3 pipeline/packs/build_packs.py --only decomposition  # refresh counts, including 佢
python3 pipeline/strokes/build.py                      # build the small local review set
python3 pipeline/strokes/build.py --missing            # next ten uncovered candidates
python3 -m unittest discover -s pipeline/strokes -v
app/tools/publish-animator.sh                         # build extended app packs locally
```

Pass `--animator PATH` to build.py, set `ANIMATOR_DIR` for the tests and pass PATH as the publisher's
first argument if using another checkout. On a fresh machine run the publisher first or run
`tools/prepare_bundled_data.sh` inside the animator checkout. The generated files in
`pipeline/out/strokes/` include the following.

- Open **preview.html** offline. The **Stroke order** grid shows completed strokes in
  black, the current stroke in red and upcoming strokes in grey. Click a tile to inspect
  that step in **Animation**, or switch views to replay the whole glyph.
  Orange dots mark starting points. The preview uses the app's light palette, timing and brush width.
  The overlap check compares filled pixels for separate left and right components.
- **characters.json** contains all 39 records with outlines, medians, components, memberships and radical indexes.
- **additional.hzb** is an independent archive of just the new records.
- **MODIFICATIONS.txt** and **Arphic-Public-License.txt** accompany the glyphs.

The publisher stages a temporary copy of the animator's bundled-data module with two sets of strokes:

- **strokes.hzp**, what the app draws from on Android, iOS and the web. It is the animator's
  `tools/fixtures/strokes.hzp` (1.14 MB for all 25,032 characters; format and packer in its
  `tools/strokepack/`), copied as it is. The publisher stops if the file is missing, damaged or holds
  a different number of characters. After changing a drawing, pack it again there first.
- The 4,096 web shards (`<n>.hzb`, drawn from the pack by `web_records`, which needs numpy), which the site's word pages and practice sheets read. They hold the drawings and part groups of
  strokes.hzp, so the site matches the app.
- A JVM archive for the checks in this folder, encoded from the records above (the source drawings).

CI includes the recipes and generator in its dependency cache keys.
The source recipes are tracked here so future builds can reproduce all 33 additions.

## Add another character

1. Look up its structure in the local decomposition pack and check the reference variants.
   The optional Rime file is only needed to look up or verify sequence codes.

   ```sh
   curl -fsSL https://raw.githubusercontent.com/rime/rime-stroke/f82e1d854e8bed022a743e6bbdeb798b6193ce07/stroke.dict.yaml -o /tmp/stroke.dict.yaml
   python3 pipeline/strokes/build.py --suggest 拃 --rime /tmp/stroke.dict.yaml
   ```

   With `pipeline/out/packs/decomposition.db` available, the command lists the parts, expected
   count and candidate stroke ranges from existing characters. It favours components already
   positioned on the correct side. Without that pack, pass the component itself to search for
   donors. Check the sequence against the character's 漢典 entry.

2. Append a tab-separated row to [characters.tsv](characters.tsv). Include the glyph, Jyutping,
   short gloss, order digits, Rime line and parts in drawing order. Use `-` for an existing glyph.
   Component labels drive the app's colours. The first part is the radical unless another has `*`.

   - **佢** starts with `亻:仁1-2`. Its 巨 uses strokes from 拒 and separate vertical and
     horizontal strokes from 直. Stroke numbers are inclusive and one-based.
     A positioned radical preserves brush weight. The optional box fits the outline and its
     median together using left and right coordinates in the 1024-unit canvas.
   - **喺** uses a whole 係 fitted to the right. Omitting the range copies the entire donor.
     A comma-separated list such as `4-5,7,6` can change the drawing order.
   - **冇** uses `𠂇:有1-2 *冂:肉1-2@395,788,389,922`. A four-value box adds top and bottom
     in screen coordinates. The source uses y up, so the generator converts via `900 - y`.
   - **喎** and **嚿** use `+` to join donors within one colour group. The top of 滑 provides
     the three-stroke top of 咼. The top of 墓 provides a three-stroke 艹 for the 20-stroke 嚿.

3. Run `python3 pipeline/strokes/build.py --rime /tmp/stroke.dict.yaml`. It checks reference lines,
   counts, basic median directions and binary round trips. Review `preview.html` for spacing,
   proportions, turns, pen lifts and writing direction. Check the app's practice mode before release.
   Unusual layouts or missing donor shapes still require a reviewed choice of strokes.
4. Update the modification notice and reference list, run the tests and republish locally.
   Leave the animator's source and the generated archives out of this repository.

## Experimental inference

The [stroke-order study](experiment/README.md) benchmarks automatic reconstruction, compares the two biáng forms, and documents how to inspect a proposed order. The production build combines these recipes with the frozen [dictionary expansion](expansion/README.md). The research drafts stay outside the app.
