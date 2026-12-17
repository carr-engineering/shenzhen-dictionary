"""Test the actual donor search, including target code guidance. No authored target imports."""

import argparse
import csv
import json
from functools import lru_cache
from pathlib import Path

from compose import Composer
from consensus import FontCheck, proof, reconstruct
from corrections import corrected_corpus
from crosscheck import Comparator
from generate import select
from quality import best_code
from references import Inputs, benchmark, build


def run(inputs, all_chars):
    with (build.HERE / 'characters.tsv').open(encoding='utf-8') as f:
        custom = {r['hanzi'] for r in csv.DictReader(f, delimiter='\t') if r['parts'] != '-'}
    target = {c for c in inputs.base if all_chars or (benchmark.test_set(c) and c not in custom)}
    corpus = {
        c: r for c, r in inputs.base.items() if c not in custom and (all_chars or c not in target)
    }
    engine = Composer(inputs, corrected_corpus(inputs, corpus))
    rows = []
    for ch in sorted(target):
        gold = inputs.base[ch]
        row = {'hanzi': ch}
        rows.append(row)
        try:
            record, checks = select(inputs, engine, ch)
        except ValueError as ex:
            if not str(ex).startswith('Cannot form even a review candidate'):
                raise
            row['method'] = 'abstain'
            continue
        row.update(method=checks['method'], flags=','.join(checks['flags']), code=checks['code'])
        if 'parts' not in checks or set(checks['flags']) - {'unihan', 'order'}:
            continue
        plan = reconstruct(checks)
        if any(p.donor == ch for p, _ in plan.parts):
            raise ValueError('target leaked')
        cross = inputs.comparator.check(ch, checks)
        row['comparison'] = cross
        evidence = proof(
            engine, ch, record, checks, plan, inputs.font, inputs.secondary, inputs.comparator
        )
        row['approved'] = int(bool(evidence))
        row['policy'] = evidence['policy'] if evidence else ''
        row['display'] = int(bool(evidence and evidence.get('display')))
        row['count'] = int(len(plan.order) == len(gold['medians']))
        row['gold'], errors = best_code(gold['medians'], inputs.refs[ch])
        row['gold_errors'] = len(errors)
        if not row['count']:
            continue
        order, error = benchmark.align(record['medians'], gold['medians'])
        row['aligned'] = int(order == list(range(len(order))))
        row['distance'] = round(error, 2)
    return rows


def summary(rows, method):
    eligible = [r for r in rows if r.get('approved') and (not method or r['method'] == method)]
    return {
        'eligible': len(eligible),
        'aligned': sum(r.get('aligned', 0) for r in eligible),
        'differences': [r['hanzi'] for r in eligible if not r.get('aligned')],
        'different_count': sum(r['count'] == 0 for r in eligible),
    }


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--output', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    args = parser.parse_args()
    args.output.mkdir(exist_ok=True, parents=True)
    inputs = Inputs(args.animator, args.sources)
    inputs.acjk = {'Ja': {}, 'ZhHans': {}, 'ZhHant': {}}
    inputs.comparator = Comparator(args.sources / 'chai.tgz')
    inputs.secondary = FontCheck(inputs.babel)
    inputs.font = FontCheck(inputs.ukai)
    inputs.codec.parse_path = lru_cache(maxsize=32768)(inputs.codec.parse_path)
    results = {}
    for name in ['heldout', 'all']:
        rows = run(inputs, name == 'all')
        benchmark.write_rows(args.output / (name + '-guided.tsv'), rows)
        results[name] = {m: summary(rows, m) for m in ['compose', 'variant']}
        print(name, results[name], flush=True)
    (args.output / 'guided.json').write_text(json.dumps(results, ensure_ascii=False, indent=2) + '\n')
