# /// script
# requires-python = ">=3.12"
# dependencies = ["numpy==2.5.5","scipy==1.18.1","pillow==13.0.0","opencv-python-headless==5.1.0.95","freetype-py==2.5.1"]
# ///
"""Measure the geometry-assisted composition engine independently of direct imports."""

import argparse
import csv
import json
from functools import lru_cache
from pathlib import Path

from compose import Composer, dependencies
from consensus import (
    FontCheck,
    agreement,
    corroborate_occurrences,
    corroborated,
    donor_projection,
    structural,
)
from corrections import reconcile
from crosscheck import Comparator
from engine import Unsupported
from generate import assessment, description
from quality import ink, reference_mask
from references import Inputs, benchmark, build


def known_runs(ch, tree, record):
    if benchmark.controlled(tree, record, 0) is None:
        return None
    gold = record['strokeComponents']
    groups = [[(i, j) for j in range(gold.count(i))] for i in range(len(tree[1]))]
    predicted = dependencies(tree[0], tree[1][0], groups, ch=ch, labels=tree[1])
    return [i for i, j in predicted] == gold


def compare(inputs, engine, ch, record, plan, ref):
    checks = assessment(inputs, ch, record, ref)
    proj, directional = donor_projection(inputs, engine.corpus, plan)
    flags = checks['flags'] + ink(record)
    checks['flags'] = flags
    eligible = agreement(engine, ch, record, checks, plan)
    comparison = inputs.font.match(ch, record) if eligible else None
    initial_flags = list(flags)
    reconcile(engine, plan, record, checks)
    second = inputs.secondary.match(ch, record)
    wu = checks['code'] in inputs.wu.get(ch, ())
    tree = inputs.spatial[ch]
    native = tree[1] == record['components']
    cross = inputs.comparator.check(ch, checks | description(plan))
    return {
        'comparison': cross,
        'occurrences': int(corroborate_occurrences(engine, ch, checks, plan, second, cross)),
        'structural': int(structural(engine, ch, record, checks, plan, second)),
        'wu': int(wu),
        'babel_mean': second[0] if second else None,
        'babel_tail': second[1] if second else None,
        'original': ','.join(initial_flags),
        'consensus': int(corroborated(inputs, ch, checks, comparison)),
        'code': checks['code'],
        'issues': ','.join(flags),
        'projection': int(proj in inputs.refs[ch]),
        'direction': int(directional),
        'native': int(native),
        'op': tree[0],
        'mean': checks['mean'],
        'tail': checks['d95'],
        'agreement': int(eligible),
        'font_mean': comparison[0] if comparison else None,
        'font_tail': comparison[1] if comparison else None,
        'unique': int(len(set(inputs.refs[ch])) == 1),
        'direct': len(plan.parts) == len(tree[1]),
    }


def run(inputs, all_chars):
    target = {c: r for c, r in inputs.base.items() if benchmark.test_set(c)}
    donors = {c: r for c, r in inputs.base.items() if c not in target}
    source_count = inputs.codec.EXPECTED_CHAR_COUNT
    # Never allow hand-composed records to carry part of a withheld glyph into training.
    with (build.HERE / 'characters.tsv').open() as stream:
        custom = {r['hanzi'] for r in csv.DictReader(stream, delimiter='\t') if r['parts'] != '-'}
    if all_chars:
        target = inputs.base
        donors = inputs.base.copy()
    for c in custom:
        donors.pop(c, None)
        if not all_chars:
            target.pop(c, None)
    if len(inputs.base) - len(custom) != source_count:
        raise ValueError('unexpected benchmark set')
    engine = Composer(inputs, donors)
    codec = inputs.codec
    codec.parse_path = lru_cache(maxsize=32768)(codec.parse_path)
    rows = []
    for ch, gold in sorted(target.items()):
        tree = inputs.spatial.get(ch)
        row = {'hanzi': ch, 'controlled': known_runs(ch, tree, gold)}
        rows.append(row)
        try:
            plan = engine.predict(ch)
        except Unsupported as e:
            row['reason'] = str(e)
            continue
        if any(p.donor == ch for p, _ in plan.parts):
            raise AssertionError('target as donor')
        predicted = engine.render(plan, build.transform, codec)
        mask = reference_mask(inputs.shapes.get(ch)[1])
        row.update(compare(inputs, engine, ch, predicted, plan, mask))
        from quality import best_code

        row['gold'], errors = best_code(gold['medians'], inputs.refs[ch])
        row['gold_errors'] = len(errors)
        row['count'] = int(len(plan.order) == len(gold['medians']))
        if not row['count']:
            continue
        order, error = benchmark.align(predicted['medians'], gold['medians'])
        row['aligned'] = int(order == list(range(len(order))))
        row['distance'] = round(error, 2)
    return rows


def summary(rows):
    eligible = [r for r in rows if r.get('consensus')]
    combined = [r for r in rows if r.get('consensus') or r.get('structural')]
    occurrences = [r for r in rows if r.get('occurrences')]
    union = [r for r in rows if r.get('consensus') or r.get('structural') or r.get('occurrences')]
    return {
        'occurrences': len(occurrences),
        'occurrences_aligned': sum(r.get('aligned', 0) for r in occurrences),
        'union': len(union),
        'union_aligned': sum(r.get('aligned', 0) for r in union),
        'union_differences': [r['hanzi'] for r in union if not r.get('aligned')],
        'combined': len(combined),
        'combined_aligned': sum(r.get('aligned', 0) for r in combined),
        'combined_differences': [r['hanzi'] for r in combined if not r.get('aligned')],
        'consensus': len(eligible),
        'consensus_aligned': sum(r.get('aligned', 0) for r in eligible),
        'differences': [r['hanzi'] for r in eligible if not r.get('aligned')],
        'total': len(rows),
        'plans': sum('issues' in r for r in rows),
        'comparable': sum(r['controlled'] is not None for r in rows),
        'correct_schedule': sum(bool(r['controlled']) for r in rows),
        'aligned': sum(r.get('aligned', 0) for r in rows),
        'close': sum(r.get('aligned') == 1 and r['distance'] <= 50 for r in rows),
    }


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--output', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    args = parser.parse_args()
    args.output.mkdir(exist_ok=True, parents=True)
    inputs = Inputs(args.animator, args.sources)
    inputs.comparator = Comparator(args.sources / 'chai.tgz')
    inputs.font = FontCheck(inputs.ukai)
    inputs.secondary = FontCheck(args.sources / 'BabelStoneHan.ttf')
    results = {}
    for name in ['heldout', 'all']:
        rows = run(inputs, name == 'all')
        benchmark.write_rows(args.output / (name + '-6.tsv'), rows)
        results[name] = summary(rows)
        print(name, results[name], flush=True)
    (args.output / 'validation.json').write_text(json.dumps(results, indent=2) + '\n')
