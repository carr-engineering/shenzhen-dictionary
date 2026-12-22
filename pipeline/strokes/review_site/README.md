# Hanzi review

A warm paper workspace puts two large brush drawings on a shared baseline, with vermilion marking the selected evidence. Choose a queue, inspect the actual strokes, compare the sources, then save a decision. Hover isolates a part, stepping advances the ink, and opening the entry chooser preserves the drawing underneath.

## Local use

Run from the repository root with the built dictionaries, packs, published JVM archive, adjacent animator checkout and [expansion inputs](../expansion/README.md) in place. Install [the reviewer requirements](requirements.txt) in the component audit environment. Preparation also needs fontTools.

```sh
work/order/env/bin/python -B pipeline/strokes/review_site/prepare.py
python3 -B pipeline/strokes/review_site/serve.py
```

Open http://127.0.0.1:8433/ and use the character field for a Hanzi or U+ code. The second command alone suffices to reopen the existing snapshot. The generated database, summary and CSV files stay under pipeline/out/hanzi-review. Run preparation again after rebuilding inputs. It makes a temporary copy of the decomposition pack, tracing the builder's choices, and verifies every decomposition row against the actual pack. No production bundle is written.

The initial build reuses Noto Sans CJK SC and Plangothic P1 and P2 from the app’s font cache,
or downloads the pinned versions using the app’s SHA-256 checks. It writes renamed WOFF
subsets and their license into the generated fonts directory. The local review server serves
only the character ranges needed on each page. Preparation checks coverage of all Han text
in the snapshot, including IDS operators, stroke labels and source references. A font sample
is a text fallback and does not imply that a stroke animation exists.

Personal reviews are appended to pipeline/strokes/review_site/decisions.jsonl. The server keeps dated versions, the compared evidence fingerprint, the choice and the text. Save this file with your project to retain the history. Export downloads a portable JSON copy. The server binds to loopback. Only run it on a trusted computer. Reviews never publish a draft or change the library. A changed evidence fingerprint reopens the case for confirmation. A saved decision may differ from the earlier component review.

## How to interpret this snapshot

* The stroke archive is the actual locally published JVM bundle under app/local-maven. The upstream artwork, base ownership overrides and additional recipes are documented in [components](../components/README.md). Each piece is an occurrence. Two instances of 木 stay separate even when they have identical labels.
* [The pack builder](../../packs/build_packs.py) reads Andrew West’s BabelStone IDS.TXT, Unicode Unihan and UCD, and Make Me a Hanzi. The source of the selected tree is captured during a separate build. Standalone index forms and strokes can terminate before an IDS is consulted. A self description such as 三 can also stop traversal. The 326 endpoints in this comparison count only single-code-point records with published artwork.
* The pack only retains compatible Make Me a Hanzi matches. The comparison checks first-level occurrence labels, including multiplicity, and their one-based stroke sets. A match at that level says nothing about deeper mappings. A missing map is a lack of evidence. The same upstream data may feed both sides.
* The position check starts with the pack's path for each stroke in the root. It only follows complete linear splits with nonempty children. It compares median centers in reading order along the expected axis on the actual drawing. It skips overlays, enclosures and uncertain mappings. A misplaced individual dot can still pass.
* [The review list](../components/review.tsv) is checked against the same stroke selections and labels used by [the component audit](../audit_components.py). Hanzi Chai 0.3.1 projections assume equivalent stroke order. AnimCJK Hans and Hant comparisons use a minimum-cost alignment of sampled medians. For 螞 the separate playback comparison uses two original drawings in their own order. The right colors there follow the geometric correspondence. The reviewed app order for 螞 now aligns with all 16 AnimCJK Hant strokes. The closing dot of 虫 moved from 13 to 6.
* The generation target follows [the original benchmark](../experiment/benchmark.py), using both scripts from both built entry tables. The 2,105 gaps in the pack and the 1,305 pending drawings overlap. The gaps export adds four draft-only headword characters absent from the pack. The 804 outside the target are classified by priority, raw headword input first, then additional Unihan characters with definitions, then recursively included parts.
* Readings use the exact headword index and distinct entry IDs as in the app. A reading is a distinct nonempty canonical reading on an entry. This excludes pronunciation notes and collapses capitalization differences. A chooser may still be needed for a surname or other entry with the same pronunciation. The 2,818 drawing children are distinct single-code-point labels from actual splits of at least two parts. This excludes multi-code-point structural expressions and unsplit fallback drawings. The separate pack cohort contains the single-code-point immediate children from all pack rows except the unknown placeholder. These measures count unique characters once, regardless of frequency.

## Review queues

The comparison starts with raw archive occurrences. The card can group several consecutive
occurrences into a named parent when expanding it reproduces their labels exactly. Lower-left
enclosures such as 辶 can be written last. Children always retain their actual path numbers.
The site mirrors these rules and lists both sets of components under Sources & assignments.

Of 2,261 raw label differences, 748 have a named grouping, 489 expand to equivalent pieces,
one uses a reviewed shared stroke and 23 have incomplete references. Of the other 1,000,
four already have recorded decisions. This leaves 996 candidate breakdowns. These are
differences in the available evidence. Some are legitimate regional or pedagogical choices.

Needs your review combines those candidates with unresolved independent comparisons and
stroke conflicts. A character counts once. Applied decisions uses the original and updated
evidence IDs in resolutions.tsv. A change to the evidence reopens the case. Preserve the
append-only decisions.jsonl history when refreshing the snapshot.

The 戋 comparison uses every four-stroke 戈 occurrence in the current archive, excluding 戋.
Sample nine evenly spaced points on each directed median. Scale each candidate and reference
independently to a unit-width, unit-height box. Compare mean pointwise Euclidean distances
without permuting strokes. The upper bar fits 53 of 73 examples better, including 戈 itself.
This test measures shape similarity. It cannot decide which analysis to teach.

## Card preview

Open /explore.html. Five example words illustrate responsive cards. The display preference and language selector simulate app settings and stay local to the browser. Root forms and sentence examples are scoped to these words. The card reads the chosen character's Unihan kDefinition and dictionary headword matches from the snapshot. Tap the large drawing to focus a component or the smaller heading character to open dictionary details. Child stroke numbers refer to the original root glyph. The example paths were chosen for these drawings. Do not generalize their stroke order to unknown child variants.

Run `python3 -B pipeline/strokes/review_site/test_site.py` to check note persistence and snapshot integrity. The dataset checks are tied to this snapshot and will need review when coverage changes.


## Drawing, structure and references

“Current app” identifies the local stroke bundle in this build. The dictionary structure is a
second input used for indexing and text. A projection shows the pack’s stroke numbers applied
to that drawing. It can be wrong when the two sources use different orders. Recommendations
are advice only. The form still requires a deliberate choice and a reason.

The seven previously unindexed drawings now have pack records. Five align directly. ⺮ is a
form of 竹. 龺 has two compatible levels of grouping. The new pack has 25,031 single characters
plus 35 synthetic records. The coverage export counts missing art separately.

For the optional CJKVI comparison, download the [CHISE-derived IDS file](https://github.com/cjkvi/cjkvi-ids)
before preparing the snapshot. The script verifies its SHA-256. This input stays outside the app.

```sh
mkdir -p work/hanzi-explorer
curl -L -sS https://raw.githubusercontent.com/cjkvi/cjkvi-ids/master/ids.txt -o work/hanzi-explorer/cjkvi-ids.txt
```

Across 2,261 raw differences, CJKVI includes the exact pack IDS alone for 1,227,
the drawing’s ordered labels alone for 353, and both for 84. Another 564 match neither rule
and 33 lack a CJKVI row. The drawing test requires simple direct operands and ignores the
operator. The pack test compares the full expression. Both accept any regional sequence.
These asymmetric checks are useful for triage. They cannot rank sources or certify a stroke.
CJKVI and CHISE share ancestry. For common mainland teaching forms also consult
[GF 0014—2009](https://www.moe.gov.cn/jyb_xwfb/gzdt_gzdt/moe_1485/tnull_45766.html).

## Comparing drawing revisions

Open [Reported drawings](http://127.0.0.1:8433/#examples/㳤/gallery) for the ten examples.
Compare page shows up to 30 pairs at a time. Select a pair for the detailed comparison.
The page link can be copied while the overview is open.
[Refreshed artwork](http://127.0.0.1:8433/#redrawn/䐨) includes all earlier and current
changes. Component spacing includes group replacements and changes to the space
allocated to each part. Stroke weight identifies pressure-only changes. Refitted
traces includes any changes to drawings derived from GlyphWiki trajectories.
A character can appear in several lists.

The left drawing comes from the built archive. The right drawing is the frozen
expansion shape. The new changes exclude all 35 earlier edits, so the frozen shape
is also the immediately preceding drawing for each new correction. The earlier
35 keep their original comparisons. Monochrome shows the silhouette. Highlight
changes dims unchanged paths in both panels. Click a stroke or use the timeline
to step through matching positions. The same comparison is available from
other queues through Before and after.

Use `prepare.py --archive path/to/all.hzb` to test a staged HZB before packaging.
With no flag the tool reads the local JVM package. The snapshot includes the
archive SHA-256. The [drawing audit](../components/README.md#drawing-quality)
explains the independent checks and residual flags.
