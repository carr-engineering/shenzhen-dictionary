# Mainland dictionary lookup headings for offline comparison

GF is one reference alongside Unihan, Make Me a Hanzi and AnimCJK. The comparison reads the app pack in read-only mode. No GF entry changes an app heading, decomposition, or animation.

[GF 0012—2009](GF-0012-2009.pdf) assigns one indexing component (部首) to each of
20,902 characters, U+4E00 through U+9FA5 inclusive. The Ministry of Education and
State Language Commission published it for the GB 13000.1 repertoire.
The [Ministry's explanation](https://www.moe.gov.cn/jyb_xwfb/xw_fbh/moe_2069/moe_2590/moe_2653/moe_2655/tnull_44653.html)
illustrates why 闻 is filed under 门 and 赣 under 音. PDF page 5 gives the selection rules.

## Files

- [radicals.csv](radicals.csv) is the transcription used by the offline report. Each row carries a Unicode character, code point, primary heading, GF heading number and one-based PDF page in Appendix A. GF numbers use the standard's own 201 headings. They are distinct from the 214 Kangxi numbers.
- [headings.csv](headings.csv) gives the start page and count for each heading in the main table. Use it to locate an entry or to cross-check the appendix counts.
- [differences.csv](reports/differences.csv) contains 8,432 rows with any differing label, written form or additional heading. Filter `heading_disagreement = 1` for the 1,855 characters where at least one available source or regional edition disagrees after form matching. Filter `animated = 1` to limit the list to the animation archive.
- [unicode-alternates.csv](reports/unicode-alternates.csv) lists all 181 GF characters with multiple [kRSUnicode](https://www.unicode.org/reports/tr38/#kRSUnicode) values. Of these, 165 have distinct radical numbers. Multiple values can also reflect a written variant or a different count of remaining strokes.
- [coverage.csv](reports/coverage.csv) compares the standard with all 22,926 characters in the published local HZB1 archive. The 15,105 shared characters leave 5,797 GF-only and 7,821 animation-only characters. Each difference includes its code point and whether the app has a decomposition row.
- [dictionary-coverage.csv](reports/dictionary-coverage.csv) separately compares GF with the 25,024 single-code-point rows in the app decomposition pack. The overlap is 15,696. There are 5,206 GF-only and 9,328 pack-only characters. Synthetic IDs are excluded.
- [summary.json](reports/summary.json) gives counts and SHA-256 values for the comparison inputs. These reports are review snapshots. The app does not load these files.

## How to read the comparison

Each source is checked over the full GF repertoire. An exact match accepts any declared heading,
including secondary Unihan values. A variant is a recognized written form from the project's
[comparison form list](../../strokes/gf0012.py). A bare 阝 can denote 阜 or 邑 and is ambiguous. For AnimCJK,
`月 (肉)` explicitly names 肉 as the heading. The original source strings and both regional
editions are retained. The combined AnimCJK column accepts a match in either edition.
Missing values never count as disagreements. A disagreement can reflect a different indexing
convention. These counts measure neither decomposition accuracy nor the correctness of stroke order.

| Reference | Available | Exact | Variant | Ambiguous | Different |
| --- | ---: | ---: | ---: | ---: | ---: |
| Unicode kRSUnicode | 20,902 | 15,502 | 3,707 | 0 | 1,693 |
| Unicode first value only | 20,902 | 15,442 | 3,699 | 0 | 1,761 |
| Make Me a Hanzi | 9,531 | 5,283 | 3,058 | 147 | 1,043 |
| AnimCJK, either edition | 8,251 | 5,933 | 1,295 | 0 | 1,023 |

Accepting all Unicode values resolves 68 differences and upgrades two written-form
matches to exact matches. For example, 初 has `18.5 145.2` (刀 with five remaining
strokes or 衣 with two). GF lists 衣. The first-value row is for comparison only.

## Transcription and verification

The [source scan](https://upload.wikimedia.org/wikipedia/commons/f/f9/GB_13000.1_%E5%AD%97%E7%AC%A6%E9%9B%86%E6%B1%89%E5%AD%97%E9%83%A8%E9%A6%96%E5%BD%92%E9%83%A8%E8%A7%84%E8%8C%83.pdf)
has SHA-256 `e373f1cddd6586a2393b5b1b23cdf2a60c16bb135da235dc492debb31e04f151`.
The 22.08 MB repository copy retains the source resolution and grayscale. It was
repacked with `qpdf --object-streams=generate --recompress-flate --compression-level=9`.
All 236 pages rendered pixel-for-pixel identically to the source with `pdftoppm -r 150`.

This is a project transcription. Appendix A (PDF pages 127–236) was segmented using the
parentheses framing each heading. The character images were matched to rendered glyphs using
[stroke order codes](https://github.com/YQ-YSY/stroke-seq_MB/tree/a2c917cc665d6ac6e921c74b32b64125a4db098e)
as an ordering aid. The printed headings came from the scan. Separate segmentation of the
main table (PDF pages 6–126) supplied section numbers and counts. Glyph matching within
each section, visual checks of ambiguous cases and comparison of all 201 section totals
were used to check assignments. The scan remains authoritative if a transcription error
is found. Review the indicated page and heading before changing the CSV and its pinned hash.

## Regenerate the offline reports

Run from the repository root with the existing pack sources, local animator checkout and
published animation archive. The comparison accepts `--animator`, `--archive` and `--pack`
overrides. The reports are generated with the Python standard library.

```sh
python3 pipeline/strokes/compare_gf0012.py --out pipeline/data/gf0012/reports
python3 -m unittest discover -s pipeline/strokes -p test_gf0012.py
```

The `app_heading` and `app_status` columns use the existing SQLite dictionary index.
Of 15,696 shared characters, 11,417 agree literally, 2,766 have recognized form differences
and 1,513 have different headings. Filter `app_status = different` to see the last set.
The independent `heading_disagreement` flag covers the three external references only.
The animation archive has seven glyphs without an index row, including the five GF characters
楱 榍 毄 碹 舯. The other two are ⺮ and 龺. These observations are for review only.

Comparison metadata uses [Unicode Unihan and UCD](https://www.unicode.org/license.txt),
[Make Me a Hanzi](https://github.com/skishore/makemeahanzi) and
[AnimCJK](https://github.com/parsimonhi/animCJK). See the
[source notices](../../strokes/expansion/NOTICE.txt) and
[AnimCJK terms](../../strokes/expansion/AnimCJK-COPYING.txt).
