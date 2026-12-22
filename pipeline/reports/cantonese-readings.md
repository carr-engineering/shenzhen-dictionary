# Cantonese character readings

The [review table](cantonese-readings.csv) covers all 245 characters where the original
dictionary had one or more readings and none matched Unicode 18.0.0
[`kCantonese`](https://www.unicode.org/reports/tr38/#kCantonese). It compares exact
single-character headwords in both scripts, including indexed alternatives and tones.
Unicode supplies a customary pronunciation for sorting and transliteration. Existing
dictionary readings can be specific to a sense, a colloquial usage or a shared script form.

## What changed

The import filled 5,810 characters across 5,106 dictionary entries. Fourteen pairs have
different readings for the two scripts. They share one entry with the traditional reading
first and the other reading indexed as an alternative. Existing readings were preserved.

Nine of the 245 disagreements now have a matching reading on a shared dictionary entry
(刊 嘎 悴 捍 捷 柿 炕 粽 苧). This is a match at the headword level. It does not imply that
every sense uses the additional reading. Of 21,642 standalone characters with Unicode
Cantonese readings, all now have a reading and 21,406 match at least one Unicode value.

## Evidence for the remaining 236

The [Rime Cantonese character list](https://github.com/rime/rime-cantonese/blob/259f0e48bba840c3a2e0d117539e96937f3d89bc/jyut6ping3.chars.dict.yaml)
is a cross-check. Its absence of a particular reading cannot establish that a dictionary
entry is incorrect. No Rime readings enter the production data.

| Disposition in CSV | Count | Interpretation |
| --- | ---: | --- |
| `both_attested` | 126 | Rime lists the Unicode value and at least one app value for this exact character. Keep sense-specific readings. |
| `retain_attested_app` | 43 | Rime supports an app reading only. Retain it. |
| `review_shared_form` | 34 | Rime supports the app reading on the paired form. Check the traditional and simplified senses separately. |
| `review_reading` | 33 | Rime lists only the Unicode reading in 30 cases, neither candidate in two, and lacks one form. Check the gloss and pronunciation before changing it. |

Across the original 245, Rime supports both sides in 134 cases, only the app in 44,
only Unicode in 31, and neither in two. It has no entry for 34. In 104 cases at least
one candidate differs only by tone. The original sources column identifies CC-Canto
(`cccanto`) and the CC-CEDICT Cantonese readings file (`cccedict_canto`).

## Priority findings

- **曱 and 甴** appear reversed in the CC-Canto single-character entries. Unicode,
  Rime and [CantoDict](https://www.cantonese.sheik.co.uk/dictionary/words/1330/)
  support 曱 gaat6 and 甴 zaat6. Check related compound spellings and tone changes
  independently of the isolated readings.
- **輛 / 辆** share an entry with loeng2. Both Unicode forms have loeng6.
  [CUHK's pronunciation index](https://humanum.arts.cuhk.edu.hk/Lexis/lexi-can/pho-rel.php?s1=l&s2=oeng)
  and Rime support loeng6 for 輛. This is a strong candidate for correction.
- **乞** has an untoned `hat` in the source alongside `hei3`. Rime lists `hat1`
  and `hei3`. Review the incomplete tone rather than replacing the second sense.
- **忄, 灬 and 罒** have CC-Canto glosses naming radicals. The app's sam1, fo2 and
  mong5 correspond to the headings 心, 火 and 網. Distinguish a radical name from
  the isolated graph's reading before substituting syu6, biu1 or muk6.
- **揙 and 鐾** have Rime entries but neither candidate is corroborated. Keep both
  cases open for lexicographic review.

## Reproduction

Run after the full dictionary build. The script checks the external file's SHA-256
and reconstructs the pre-fallback comparison by excluding only readings added to
existing dictionary entries. The result was checked against the original database.

```sh
curl -fsSL https://raw.githubusercontent.com/rime/rime-cantonese/259f0e48bba840c3a2e0d117539e96937f3d89bc/jyut6ping3.chars.dict.yaml -o pipeline/out/rime-chars.yaml
python3 pipeline/review_cantonese.py pipeline/out/rime-chars.yaml
```
