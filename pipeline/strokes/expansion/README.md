# Dictionary stroke coverage

The target is every distinct Hanzi in simplified and traditional headwords in the Mandarin and Cantonese entry tables. Definitions, examples and other text are outside that denominator. [The last audit](results.json) separates dictionary hits from extra library records. The baseline is inherited from the pinned animator plus the Cantonese recipes. Counting it as available does not certify every historical choice.

## How to reproduce the audit

Use the animator revision in [ci/deps.lock](../../../ci/deps.lock). Build both dictionaries and cache the IDS and Unihan inputs for the [pack builder](../../packs/build_packs.py). The [original study](../experiment/README.md) documents the split, alignment metric, input checksums and earlier experiments. From the dictionary root on macOS or Linux, with ar, xz-capable tar, curl, unzip and uv available, run the following.

```sh
dir=pipeline/strokes/expansion
out=pipeline/out/stroke-coverage
animator=../shenzhen_hanzi_animator_kmp
sh "$dir/prepare.sh"
uv venv --python 3.14 work/coverage/env
python=work/coverage/env/bin/python
uv pip install --python "$python" -r "$dir/requirements.txt"
"$python" -m unittest discover -s "$dir"
"$python" "$dir/validate.py" --animator "$animator"
"$python" "$dir/guided.py" --animator "$animator"
"$python" "$dir/generate.py" --animator "$animator"
"$python" "$dir/spatial_check.py" --animator "$animator"
"$python" "$dir/trace_order.py" --animator "$animator"
"$python" "$dir/search.py" --animator "$animator" --benchmark
"$python" "$dir/paired.py" --animator "$animator"
"$python" "$dir/approve.py" --animator "$animator" --preview
"$python" "$dir/viewer.py" --animator "$animator"
"$python" "$dir/audit.py" --animator "$animator"
```

- Use an archive of the pinned revision if the sibling checkout has local changes. The normal app build reads the frozen [release](released.json.gz) and never loads the research dependencies or drafts.
- The generator can run on a small set such as `--only 𰻞𰻝`. This writes to a separate `sample` directory. A partial ledger cannot replace the full release.
- Review `coverage.tsv` for one row per dictionary Hanzi. Inspect `queue.tsv` and `ledger.json.gz` for the proposed donors, exact boxes, stroke permutations, failures and fingerprints. The audit flag `--require-complete` fails while any target remains outside the release.
- Open `pipeline/out/stroke-coverage/review.html` beside its pages directory. Search by Hanzi or code point. Step through the grid, compare the reference overlay and component bounds, inspect discrepancies, and export locally saved decisions. Local storage depends on the browser and file URL. Keep exported reviews.
- Pass the full set of decisions to `approve.py --reviews review.json --preview`. Review the proposed archive separately. A note is required to accept a record. A changed fingerprint, unresolved flags, missing target or changed result on regeneration stops an approval. Automatic checks can resolve only the documented component and count cases below. Keep explicit corrections in source. Run without `--preview` only after reviewing the batch. Run viewer and audit again after approval. Release evidence travels with the records.

## Checks and limitations

The [composer](compose.py) selects position-specific donors and orders stroke occurrences by dependency. [Exceptions](exceptions.json) cover 啟, 戊 and 齑 and are tied to a decomposition and exact group sizes. They were added after looking at the answers. With component sizes supplied, 7,458 of 7,458 schedules match. This test omits 2,149 records and cannot verify the order inside a component.

For the end-to-end prediction test, the generator has spatial structure, donor artwork and GlyphWiki geometry. The target never supplies a template. The holdout excludes 1,948 original characters and all manual additions from the donor set. The full run excludes the current target and all manual donors. The two runs overlap. Thresholds and rules have been examined on this dataset, so treat the results as regression tests. Automatic order alignment uses a minimum-cost assignment of sampled directed centerlines. It can confuse similar strokes. The geometry score counts aligned cases within 50 units on a 1,024-unit canvas. The new layout improves held-out close cases from 998 to 1,007 and reduces full-library close cases from 5,378 to 5,349.

Production drafts also try alternate donors, authored animations, regional variants, and, last, variable-width trajectories from skeletons. These routes are separate from the blind prediction scores. A skeleton segment need not represent one pen stroke. Traces are for review. See [donor checks](donor-checks.tsv) for specific brush-entry and slope exceptions. A direction recovered before scaling requires agreement with the projected full donor sequence and preservation of segment directions. Frame refitting tries the smallest inset that removes ink collisions.

Release checks include count, sequence, filled ink, median reveal, edge and overlap checks. Five-class sequence matches alone cannot detect a swap of two horizontals. The first two composition policies require two named parts, a unique Rime code, agreement with Wu, base-library donors, matching projection and scale limits. The first also requires donor directions and native reference rectangles. The second uses the independently rendered BabelStone Han font. The font check uses the greater of both directed mean distances and 95th percentiles in a 128-pixel square, with limits of 3.5 and 10 pixels for these two policies. GlyphWiki thresholds are 6.5 and 16 pixels. GlyphWiki also assists positioning and is not an independent font test. Separate sources can share original data. See [the policies](consensus.py) for exact criteria.

[The two biáng recipes](variants.py) use a three-stroke 辶. Rime and Wu agree on the selected 57 and 42 strokes. The traditional [Wikimedia animation](https://commons.wikimedia.org/wiki/File%3ABi%C3%A1ng-order%28complete%29.gif) uses a different mnemonic. The [external study](../experiment/README.md) records the specific divergence and the other published counts. The recipes remain outside the blind benchmark.

## Validation with target guidance

[The guided benchmark](guided.py) also tries alternate donors from the training set, using target codes. It removes all AnimCJK targets and donors and withholds the target's own artwork. This measures the release rules on comparable plans. Report count disagreements separately even when a mainland form is attested. Count matches are a prerequisite for an alignment comparison. All mismatches remain in the denominator of the raw agreement metric.

[The comparator](crosscheck.py) reads the versioned package in memory. It resolves identity, derived and spliced forms recursively and replays explicit runs around enclosures. It compares the resulting feature sequence to the selected subsequences from donors. It checks the order of part occurrences including local stroke indices separately. The equivalent case allows different component names when the complete feature lists of the corresponding parts and occurrence schedules match. The checker prefers G-tagged models when available, with the first listed model as a fallback. It never supplies drawing paths to the generator.

The occurrences policy requires the donor projection to match the target Rime sequence, agreement with Wu where available and the above feature and occurrence checks. It uses the same GlyphWiki limit with an independent font check of at most 4.25 and 12 pixels for BabelStone Han or 3.5 and 10 for UKai. It records the selected form when the first Unihan count differs. That exception requires exact component names and all three sequence sources. The independent feature check can also resolve a narrowly defined direction warning such as a slanted upright. See [the additional geometric tests](corrections.py). Any remaining flag keeps the record out of the app.

The audit writes each selected count discrepancy to `display-counts.tsv` alongside the original total and rationale. The raw ledger preserves the original flags and never substitutes a corrected score for a blind prediction. Regional variants, same-class permutations and decorative hooks remain important review risks. A reviewed override takes priority over the default. For example, the seven-stroke 佢 remains unchanged even though Wu and the component model give six.

## How a correction is reproduced

The [order corrections](donor-order.tsv) operate on a copy of the donor library. The start column and local permutation are one-based. Each complete path moves with its median and component assignment. A moved stroke must have a compatible direction. The complete corrected donor code must occur in both Chinese tables. The original animator records remain unchanged. The release records the original zero-based indices on affected parts. The guided benchmark applies the same transformations to the available training donors. That accounts for some disagreements with inherited regional forms.

[Alternate donor search](repair.py) uses each part's position, projected codes and direction to try substitutions. Run it after generating the full draft set. Its output in the work directory is a proposal. [Selected substitutions](substitutions.json) pin the previous and replacement digests. The generator verifies slot identity and donor membership and regenerates both sets of paths. Independent comparisons are used for selection. Do not interpret the resulting scores on the chosen subset as blind predictions.

The [first layout pass](fitting.py) adjusts component rectangles against the GlyphWiki skeleton. The [second pass](packing.py) also measures ink contact and nearby ink throughout a wider search. [Layout decisions](adjustments.json) and [visually checked fits](ink-review.json) pin the exact before and after drawing. [Held drawings](holds.tsv) remain excluded while their fingerprints match. The generator can search for other drawings of the same characters.

Use `contact.py characters.txt destination` to render pairs of a candidate and a locally rasterized source. The index stores each cell, character, comparison source and fingerprint. The [shape](shape-review.tsv), [regional](regional-review.tsv) and [display](display-review.tsv) reviews are visual comparisons with separate code checks. The sheet number is local to the individual batch. They do not imply endorsement by the reference authors.

## Additional order checks

Whole components from Chinese AnimCJK can stand in as donors when their label is identical and every stroke is retained. The occurrence checks still require the complete donor projection and independent model. A frame with a mixed decomposition is accepted only if the insertion offset equals the explicit opening run, followed by the complete inner component and the remaining outer strokes.

The [spatial test](spatial_check.py) compares repeated stroke classes using the axis separating components or the most distinctive displacement inside a primitive. The spatial policy requires every such pair to be resolved, plus an attested code for every donor, a matching feature schedule, Wu agreement and the same geometry checks. Its negative controls swap each pair in eligible records. Detecting every swap in this selected subset is an implementation check. It neither measures all errors nor extends to unresolved pairs. This test and the trajectory test include the manual Cantonese records and use 1,958 hash-selected records, compared with 1,948 for the guided holdout.

For left-side 车, some comparison entries import the standalone order 1512. A [contextual comparison](crosscheck.py) uses the left-hand order 1521 only with the original 轮 donor and identical positional sequences in 轮, 转, 轨 and 轻. It requires the original right component sequence, all scheduled occurrences and the target code in Rime. Evidence identifies this choice.

The [trajectory solver](trace_order.py) groups connected KAGE segments and proposes the least-displaced compatible assignment to a Chinese order code. It preserves file order for repeated classes. [Pen outlines](pen.py) use variable pressure and apply the same rise to outlines and medians. Each [reviewed trajectory](trace-review.json) must reproduce the reviewed ink from the archived skeleton. Verification checks the full Chinese code, the fine stroke features using KAGE end and turn forms, every same-class pair by location or distinctive stroke features, the BabelStone Han raster, ink checks and a separate side-by-side visual review. Wu is checked whenever present. A missing Wu entry is distinct from a conflict. The app reader checks the permutation, number of pair comparisons and review status. The audit splits stable and reordered trajectories and reports count differences and alignment. Partial cases in the trajectory benchmark are excluded from this release route.

## Reproducing the correction passes

Run these proposal tools after generating the drafts and trajectory index. They read the same pinned sources. Each skips already released entries. The review files keep the exact source selections and before and after fingerprints, so normal replay does not depend on reproducing the order of an old review sheet.

```sh
"$python" "$dir/projection.py" --animator "$animator"
"$python" "$dir/weight.py" --animator "$animator"
"$python" "$dir/alternatives.py" --animator "$animator"
"$python" "$dir/search.py" --animator "$animator"
for batch in "$out" "$out/alternatives" "$out/search"
do
    "$python" "$dir/nibs.py" --animator "$animator" --folder "$batch"
    "$python" "$dir/contact.py" --folder "$batch/brushes" "$batch/brushes/characters.txt" "$batch/brushes/sheets"
done
```

The [projection pass](projection.py) checks the selected subsequence of each donor against a full attested code, preserves the direction of each line, verifies the scheduled fine features and rejects any contradictory spatial comparison. An unresolved position here has separate evidence from the ordered donor and component schedule. The [review file](projection-review.tsv) records visual inspection including regional forms, layout and the displayed count. [Weight corrections](weight.py) move outline controls relative to the nearest point on the full median and leave the pen paths unchanged. Each [selected correction](weight-review.json) must pass all ink checks again.

The [component rules](blocks.py) recognize exact drawing signatures and preserve a map back to the source segments. In 臣 the two legs of the final turn are separated in the drawing file. The calligraphic entry mark on the rising stroke in 氵 is grouped with the rise. The [membership check](correspondence.py) can resolve a pair when a named component occurs once in both models and contains exactly the same strokes. For a pair inside a named part the [template check](template_check.py) requires agreement on the local code and a unique mutual nearest directed stroke for every position in an independent drawing of that part. It never uses the target as a template. Trajectory checks may use other characters in the same hash partition as references. Only the blind donor benchmark withholds the entire partition.

[Local alternatives](alternatives.py) try exchanges, rotations and realignment to the previous draft. The [bounded search](search.py) considers bijections between the source strokes and the requested sequence. It tests fine types and spatial relations during search and abstains on exhaustion or ambiguity within a source. Multiple successful sources must agree by directed matching. This is reference-assisted correction. The benchmark compares against library medians after selection. The independent model participates in selection, so its agreement is not a blind accuracy estimate. Only source identifiers and the chosen permutation are needed to draw a selected result.

[Outline transfer](nibs.py) selects strokes from the base library by direction, length and shape. It records each source character and zero-based stroke index. A null entry keeps the synthetic pressure profile. [Paired verification](paired.py) checks an existing drawing against separately reconstructed Chinese trajectories by a minimum-cost assignment that ignores stroke indices. Incomplete positional comparisons are allowed there only for unchanged source order. [The review table](paired-review.tsv) records each selected drawing.

The pinned comparison model references a nonexistent fourth stroke of 弓 in 弔. The [guarded correction](crosscheck.py) retains the three real references and the model's own vertical, matching 5152 in Rime and Wu. The check fails if the upstream pattern changes.

By default `approve.py` replays all approvals and stops if any previous entry fails. Use `--incremental` for a local iteration only. It keeps previous evidence for unchanged records. Rebuild without it before distributing refreshed evidence. Run the pack audit and playback again after changing the frozen release.

## App integration

Run the following from the root after approval. The local publisher builds a temporary data module for Android, JVM, iOS and web. Playback checks exercise the JVM decoder, final animation frame and practice mode using the stored medians. This verifies mechanical playback only. It does not grade human handwriting or establish linguistic accuracy.

```sh
python3 pipeline/packs/build_packs.py --only decomposition
# The JVM archive in app/local-maven is of the old library, 0.1.0 (its script publish-animator.sh is gone since 2026-12-24).
jar=app/local-maven/engineering/carr/shenzhen-hanzi-animator-bundled-data-jvm/0.1.0/shenzhen-hanzi-animator-bundled-data-jvm-0.1.0.jar
unzip -p "$jar" strokes/all.hzb > "$out/bundled.hzb"
sh "$dir/check-playback.sh" "$out/bundled.hzb" "$out/released-counts.tsv"
sh "$dir/check-playback.sh" "$out/drafts.hzb" "$out/counts.tsv"
"$python" "$dir/audit.py" --animator "$animator" --archive "$out/bundled.hzb"
```

## Inputs for a future standalone repository

[Preparation](prepare.sh) pins downloads. [References](references.py) verifies SHA-256 and records revision IDs. Keep [NOTICE](NOTICE.txt), the original licenses and modification history with distributions. Moving the generator to an LGPL project does not change the underlying data terms.

| Source | Role and boundary |
|---|---|
| [hanzi-writer-data](https://github.com/chanind/hanzi-writer-data/tree/68d10a4b21150cae5e1ebbd223eed289cf32d90c) and [AnimCJK](https://github.com/parsimonhi/animCJK/tree/5bcfadee2ecdea8f87bea22fef6985017b116191) | The app's drawing assets and adapted Chinese graphics retain the Arphic Public License. Japanese source graphics require regional review. |
| [Make Me a Hanzi](https://github.com/skishore/makemeahanzi/tree/618dbab8a8ddefb958763c8b4afbaa741a4460de) | Component assignments. Keep the LGPL-3.0-or-later metadata separate from graphics. |
| [BabelStone IDS](https://www.babelstone.co.uk/CJK/IDS.TXT) and [Unihan](https://www.unicode.org/reports/tr38/) | Spatial structure, counts and variant hints. Keep the pinned pack sources and notices described in the study. |
| [GlyphWiki](https://glyphwiki.org/dump.tar.gz) | Layout, review overlays and draft trajectories. The daily dump changes. The archived subset includes transitive references with explicit versions. Its [license](GlyphWiki-LICENSE.txt) permits reuse and modification. |
| [Rime](https://github.com/rime/rime-stroke/tree/f82e1d854e8bed022a743e6bbdeb798b6193ce07) and [Wu](https://github.com/takushun-wu/han-ideographs-stroke-order/tree/9fda75e04642ea9aec17afa0434c91b2fd6a90df) | Five-way code comparisons. Rime is LGPL v3. Wu is CC0. Keep the comparison sources separate from the artwork. |
| [UKai](https://packages.debian.org/fonts-arphic-ukai) and [BabelStone Han](https://www.babelstone.co.uk/Fonts/Han.html) | Rasterized locally for tests. The app includes neither font. |
| [Hanzi Chai 0.3.1](https://www.npmjs.com/package/hanzi-chai/v/0.3.1) | Versioned local comparator for verification. The validator reads the packaged data without executing package code. Do not redistribute the upstream data as LGPL. No separate permission to relicense that data was established. |
