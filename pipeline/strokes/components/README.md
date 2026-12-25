# Stroke ownership for the dictionary

The shipped set has 9,574 animator characters, 33 Cantonese additions and 13,319 expansion records. A component is an occurrence in a specific drawing. Identical labels such as the two 木 in 林 keep separate indices. The list follows the first stroke of each occurrence. A component can resume later in the animation. Its spatial position is independent of that order.

Every stroke has an owner. A radical is a selection of strokes within a single occurrence. It can occupy only part of that occurrence. The dictionary has no radical for 〇, whose one stroke still has an owner. A one-piece fallback means no finer split has been accepted at this level. The metadata does not assert a unique etymological analysis.

## Inputs

- `base.json.gz` expands byte-for-byte to the animator's `tools/fixtures/component-units.json`. It includes the corpus hash and source tiers. The animator imports AnimCJK, falls back to Make Me a Hanzi and uses drawing-specific ranges from `tools/component-strokes.tsv`. A verified exception records a path check. Human review has a separate status. The snapshot lets the codec pinned in `ci/deps.lock` build the same data without the local generator changes.
- `../characters.tsv` contains the Cantonese recipes. They are the authority for those additional drawings.
- `expansion.tsv` pins the original compressed release by SHA-256. Columns are character, indexing radical, radical stroke positions, component assignments and basis. Ranges are one-based and inclusive. The codec uses zero-based indices. Only `-` indicates no radical. Labels may be complete IDS expressions or identifiers from the decomposition pack.
- The 12,022 `release` rows reproduce the original occurrences. The 95 `order` rows only renumber occurrences. The 1,182 `ids` rows use the IDS pack, fitted stroke positions and drawing-specific exceptions. The 20 `atomic` rows retain a single piece. Radical selections use the pack's indexing character, positional forms and nested occurrences of matching length, with explicit ranges for irregular drawings. The TSV records the assignments before the subsequent review. The builder never runs a geometric solver to guess an unreviewed replacement.
- `review.tsv` records discrepancies found in the independent comparison. The script binds each decision to the exact labels, stroke selections, radical and dissenting checks. A changed or new discrepancy requires review. The numbers measure overlapping reference coverage, not overall accuracy. For example, a model can write a component consecutively while the stored drawing interleaves it.

## Corrections following review

The app applies the explicit recipes and playback edits in `../build.py` after validating
the pinned upstream layers. The original source data remains reproducible. 螞 moves the
outline, median, component and radical together. 亐 and 勗 use reviewed Unicode lookup
alternatives for display, with every Unicode lookup retained. The app groups named parents
in ComponentFocus.kt. The shared paths in 釜 and 㔺 each have one playback index and two
selectable owners. The reviewer checks the resulting sets against the shipped stroke counts.

## Stroke joins

For two pen endpoints within six units on the 1024-unit canvas, measure the common ink
of their two filled paths on a 256-pixel grid. Flag overlaps below 12 pixels, including
tips that barely touch. The check targets fragile corners. It does not detect arbitrary
missing strokes, validate all intersections or certify calligraphic quality.

The draft generator writes `join-proposals.json.gz` separately so a proposed outline
cannot invalidate the original review evidence. For new drawings with flagged joins,
the release step requires a correction or a manual acceptance tied to the drawing hash.
Run `check_joins.py` on the final artwork as well. Inspect the proposed corners before
pinning them in `joins.py`. For 㢳 and 㭚 the entire six-stroke right side is fitted as
a unit from 旅. The two glyphs retain their respective stroke order and ownership.
The reviewer’s Refreshed artwork queue compares these with the original outlines.

## Verify

Run from the dictionary root. The ordinary build uses the Python standard library and the animator codec. The additional comparison uses the expansion environment, pinned files under `work/coverage`, the generated decomposition pack and the animator's component tools. Package verification also uses Node for Brotli. The explorer checks use the local experimental build.

```sh
python3 -B pipeline/strokes/build.py
python3 -B -m unittest discover -s pipeline/strokes
python3 -B -m unittest discover -s pipeline/strokes/expansion
python3 -B -m unittest discover -s pipeline/strokes/experiment
# The JVM archive in app/local-maven is of the old library, 0.1.0 (its script publish-animator.sh is gone since 2026-12-24).
python3 -B pipeline/strokes/verify_packages.py
python3 -B pipeline/strokes/check_joins.py
mkdir -p pipeline/out/component-audit
unzip -p app/local-maven/engineering/carr/*bundled-data-jvm/0.1.0/*-0.1.0.jar strokes/all.hzb > pipeline/out/component-audit/bundled.hzb
python3 -B pipeline/strokes/audit_components.py --archive pipeline/out/component-audit/bundled.hzb
sh pipeline/strokes/expansion/check-playback.sh pipeline/out/component-audit/bundled.hzb pipeline/out/component-audit/counts.tsv
python3 -B pipeline/strokes/expansion/audit.py --archive pipeline/out/component-audit/bundled.hzb
python3 -B pipeline/strokes/check_partgen.py
python3 -B ../shenzhen_hanzi_animator_kmp/tools/partgen/check.py
```

## Change an assignment

Inspect the original median and outline at each disputed stroke. Preserve release evidence and animation order. For the base, change the source exception in the animator, run `python3 tools/build_components.py` there, then regenerate the snapshot with `gzip -n -c ../shenzhen_hanzi_animator_kmp/tools/fixtures/component-units.json > pipeline/strokes/components/base.json.gz` from the dictionary root. For the expansion, update the TSV. Recompute the digests in `component_data.py` over the **uncompressed** base JSON and the exact UTF-8 TSV bytes. Rerun the checks above before accepting the new digests. A new artwork release also requires a new source hash, revalidation of the positions and review of changed records. The app's two palettes must each cover the maximum number of occurrences.

The experimental partgen draws alternative outlines. Its layout and donor fit diagnostics are separate from the shipped artwork. The explorer keeps donor details under D/d where a radical unites several fitted drawings. P/p hold display occurrences and Q/q hold spatial children. To regenerate, run `tools/partgen/standard.py` and then `tools/partgen/compose.py` in the animator checkout after the dictionary build.

## Drawing quality

The normal build replays [refits.json](refits.json) using the source and result
hash of each record. Every recipe selects original animation strokes, optionally
resizes entire groups, and adjusts selected outlines around their directed
medians. A piece stores the donor, one-based selection, target bounds in screen
coordinates, and zero-based playback slots. An empty donor refers to the old
drawing. Pressure pairs store a zero-based slot and multiplier. All donor paths
come from the pinned corpus. The previous 35 edits are excluded. The plan
cannot replace component names, stroke assignments or radical indices.

Run from the repository root using the [expansion inputs](../expansion/README.md)
and dependencies. The offline pass produces a candidate plan. Compare the plan
to the reviewed version before accepting a change.

```sh
work/order/env/bin/python -B pipeline/strokes/expansion/refine.py
cmp pipeline/out/drawing-quality/refits.json pipeline/strokes/components/refits.json
work/order/env/bin/python -B pipeline/strokes/expansion/check_drawings.py
work/order/env/bin/python -B pipeline/strokes/check_joins.py
```

The draft generator also writes `drawing-risks.tsv` for stretched drawings and
all trajectory cases. New extreme width outliers require a repair or a decision
bound to that drawing. Run the package, playback and component tests above
after updating the plan.

### What the measurements mean

On the 1024-unit canvas, estimate average pen width by dividing filled stroke
area by median arc length. The target varies by writing direction and total
stroke count, calibrated against Hanzi Writer drawings. For width ratio r,
the outlier score is the largest of 1, r and 0.92/r across the character.
This is a screening heuristic. Dots, dense forms, tiny hooks and regional
differences can be legitimate outliers.

The first sweep adjusts pressure. A second pass redistributes space between
parts and retries adjustments individually where a single counter prevented
a complete correction. Traces first seek a matching named component with
the same stroke sequence, direction and similar geometry. Synthetic strokes
can use fitted pen shapes when there is no acceptable whole component.
The automatic path checks prior contacts, enclosed spaces, new overlaps,
reveal coverage and weak joins. Explicit layouts in `refine.py` have separate
visual review because they can deliberately change the earlier intersections.
For 䥥 the existing diagonal touches strokes 13 and 16. The 亷 group and 釒
must remain separated. In 䘙 the target writes the turn before the vertical,
so the first two 韋 donor strokes enter the opposite slots.

BabelStone Han provides a shape comparison when available. Each reference
pair records the mean and 95th percentile of the larger directed ink distances
on a normalized 128-pixel square. The two rows are before and after. A closer
match to a printed font alone cannot establish a better handwritten glyph.
The second check uses UKai separately. Its output, `all-drawings.tsv`, includes
all bundled artwork and non-shipping drafts with their sources kept distinct.

### Review results

Across 13,319 expansion drawings, 4,842 changed. Of those, 4,234 have only
pressure changes, 218 have redistributed spacing, 186 use matching component
groups, 136 use matched strokes and 68 use explicit layouts. All ten reported
characters have comparisons. Of 798 trajectory drawings, 332 changed.
The others either had prior edits or lacked a passing replacement.

The count above 1.42 fell from 3,123 to 193. Above 1.75 it fell from 596 to
five. I inspected these five separately. 㑴 and 𨉖 have earlier reviewed
corrections, 襕 is a direct AnimCJK drawing, and 𰻝 and 𰻞 use deliberately
compact recipes. Retain those forms. Neither threshold certifies visual quality.

BabelStone Han covered 4,817 changes. For the other 25 the visual comparison
used Plangothic. The second check flagged 欵 and 甒 for greater UKai distances.
Both retain the intended forms and remove excessive weight differences.
Their mean distances to BabelStone Han decreased. Keep both changes.
