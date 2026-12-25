# /// script
# requires-python = ">=3.12"
# dependencies = ["scipy==1.18.1", "numpy==2.5.5", "pillow==13.0.0"]
# ///
"""Offline stroke-order experiment. Does not stage or publish animation assets."""

import argparse
import csv
import gzip
import hashlib
import itertools
import json
import math
import sqlite3
import sys
import zipfile
from collections import Counter, defaultdict
from functools import cache
from pathlib import Path

import numpy as np
from engine import ENCLOSURES, LINEAR, Engine, Unsupported, schedule
from scipy.optimize import linear_sum_assignment

HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(HERE.parent), str(HERE.parents[1] / 'packs')]

import build
import build_packs as packs


def test_set(ch):
    return hashlib.sha256(ch.encode()).digest()[0] < 51


def headwords():
    groups = {}
    for name in ('mandarin', 'cantonese'):
        db = HERE.parents[1] / 'out' / f'{name}.db'
        with sqlite3.connect(db.as_uri() + '?mode=ro', uri=True) as conn:
            words = {
                s for row in conn.execute('select distinct trad,simp from entry') for s in row if s
            }
        groups[name] = {ch for word in words for ch in word if packs.is_han(ch)}
        groups[name + '_single'] = {ch for ch in words if len(ch) == 1 and packs.is_han(ch)}
    groups['all'] = groups['mandarin'] | groups['cantonese']
    groups['single'] = groups['mandarin_single'] | groups['cantonese_single']
    return groups


def traditional_forms():
    with zipfile.ZipFile(packs.source('unihan/Unihan.zip')) as archive:
        lines = archive.read('Unihan_Variants.txt').decode().splitlines()
    return {
        chr(int(line[2:].split()[0], 16))
        for line in lines
        if line.startswith('U+') and '\tkSimplifiedVariant\t' in line
    }


def trees():
    result = {}
    for ch, entries in packs.load_ids()[0].items():
        for regions, text in sorted(entries, key=lambda item: 'G' not in item[0]):
            try:
                node = packs.parse_ids(text)
            except packs.IdsError:
                continue
            if isinstance(node, tuple):
                result[ch] = node
                break
    return result


def read_rime(path):
    codes = defaultdict(list)
    for line in path.read_text(encoding='utf-8').splitlines():
        fields = line.split('\t')
        if (
            len(fields) >= 2
            and len(fields[0]) == 1
            and fields[1]
            and not set(fields[1]) - set('hspnz')
        ):
            codes[fields[0]].append(fields[1].translate(str.maketrans('hspnz', '12345')))
    return codes


def shape(line):
    """Tie-break only between reference codes for a donor of the same length."""
    x, y = line[0]
    dx, dy = line[-1][0] - x, y - line[-1][1]
    length = sum(math.dist(a, b) for a, b in itertools.pairwise(line))
    # A long vertical with a short hook belongs to class 2 in the
    # mainland convention. Taiwanese input methods may encode the hook as 5.
    if dy > 220 and max(px for px, py in line) - min(px for px, py in line) < 0.28 * dy:
        return '2'
    if math.hypot(dx, dy) < 0.82 * length:
        return '5'
    if dx > abs(dy):
        return '1'
    if dy > abs(dx) * 4 and length > 160:
        return '2'
    return '3' if dx < 0 else '4'


class Codes:
    """Post-hoc annotation of predictions. Never used to choose parts or order."""

    def __init__(self, donors, reference):
        self.donors, self.reference = donors, reference
        self.annotate = cache(self.annotate)

    def annotate(self, ch):
        lines = self.donors[ch]['medians']
        forms = [s for s in self.reference.get(ch, ()) if len(s) == len(lines)]
        if not forms:
            return '?' * len(lines)
        expected = ''.join(map(shape, lines))
        return min(forms, key=lambda s: sum(a != b for a, b in zip(s, expected)))

    def project(self, plan):
        forms = [self.annotate(part.donor) for part, _ in plan.parts]
        return ''.join(forms[i][plan.parts[i][0].indices[j]] for i, j in plan.order)


def sample(points):
    # Equal arc-length intervals preserve stroke direction and bends.
    a = np.asarray(points, dtype=float)
    dist = np.r_[0.0, np.cumsum(np.linalg.norm(np.diff(a, axis=0), axis=1))]
    grid = np.linspace(0, dist[-1], 7)
    return np.column_stack([np.interp(grid, dist, axis) for axis in a.T])


def align(predicted, actual):
    # Strip sequence information from the assignment. Restore it only for scoring.
    ids = sorted(range(len(actual)), key=actual.__getitem__)
    p = np.stack(list(map(sample, predicted)))
    a = np.stack([sample(actual[i]) for i in ids])
    cost = np.linalg.norm(p[:, None] - a[None, :], axis=3).mean(axis=2)
    rows, cols = linear_sum_assignment(cost)
    return [ids[i] for i in cols], float(cost[rows, cols].mean())


def controlled(tree, record, version):
    if not tree or tree[0] not in LINEAR + ENCLOSURES or tree[1] != record['components']:
        return None
    gold = record['strokeComponents']
    if None in gold or len(set(gold)) != len(tree[1]):
        return None
    bags = [[i] * gold.count(i) for i in range(len(tree[1]))]
    return schedule(tree[0], tree[1][0], bags, version) == gold


def evaluate(engine, targets, reference, version, debug=False):
    codes = Codes(engine.corpus, reference)
    stats = Counter(total=len(targets))
    failures, missed = Counter(), Counter()
    rows = []
    for ch, gold in sorted(targets.items()):
        tree = engine.trees.get(ch)
        ids = packs.tree_text(tree) if tree else ''
        row = {'hanzi': ch, 'ids': ids, 'gold': len(gold['medians'])}
        rows.append(row)
        control = controlled(tree, gold, version)
        if control is not None:
            row['schedule'] = int(control)
            stats['comparable'] += 1
            stats['schedule'] += control
            if not control:
                missed[ids[:2]] += 1
        try:
            plan = engine.predict(ch, version)
        except Unsupported as e:
            failures[str(e)] += 1
            row['reason'] = str(e)
            continue
        stats['generated'] += 1
        row['donors'] = ''.join(p.donor for p, _ in plan.parts)
        row['predicted'] = len(plan.order)
        code = codes.project(plan)
        if '?' not in code and reference.get(ch):
            stats['comparable_code'] += 1
            stats['code'] += code in reference[ch]
            row['code_match'] = int(code in reference[ch])
        if len(plan.order) != row['gold']:
            failures['count ' + ids[:2]] += 1
            row['reason'] = 'count'
            continue
        stats['count'] += 1
        order, error = align(engine.lines(plan), gold['medians'])
        correct = order == list(range(len(order)))
        row.update(aligned=int(correct), error=round(error, 2))
        stats['aligned'] += correct
        stats['within50'] += correct and error <= 50
        stats['joint'] += correct and error <= 50 and row.get('code_match') == 1
        if not correct:
            failures['align ' + ids[:2]] += 1
    if debug:
        print('misses', missed.most_common(20), failures.most_common(26))
    print(version, stats, flush=True)
    return dict(stats), rows


def write_rows(path, rows):
    with path.open('w', encoding='utf-8', newline='') as f:
        writer = csv.DictWriter(
            f, fieldnames=list(dict.fromkeys(k for r in rows for k in r)), delimiter='\t'
        )
        writer.writeheader()
        writer.writerows(rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    parser.add_argument('--rime', type=Path, help='Pinned stroke.dict.yaml for benchmarking')
    parser.add_argument('--inspect', metavar='HANZI', help='Print predicted plans without reference codes')
    parser.add_argument('--output', type=Path, default=HERE.parents[1] / 'out/stroke-experiment')
    parser.add_argument('--gif', type=Path, help='Run dictionary audit and reference comparisons')
    parser.add_argument('--dev', action='store_true')
    parser.add_argument('--versions', default='012345')
    args = parser.parse_args()
    if not args.versions or set(args.versions) - set('012345'):
        parser.error('select versions from 0 through 5')
    for source in ('ids/IDS.TXT', 'unihan/Unihan.zip'):
        if not (packs.SRC / source).is_file():
            parser.error(f'missing cached pack source {source}')
    sys.path.insert(0, str(args.animator.resolve() / 'strokes/tools'))
    import generate_stroke_data as codec

    raw = gzip.decompress(codec.SOURCE.read_bytes())
    if (
        hashlib.sha256(raw).hexdigest()
        != 'd6db1e36007c41b2d68132975bfc132a64f50b9ceae4254730918ba8ea3d5ced'
    ):
        raise ValueError('Expected pinned base animation corpus')
    base = json.loads(raw)
    with (HERE.parent / 'characters.tsv').open(encoding='utf-8') as f:
        merged = base | build.generate(codec, base, csv.DictReader(f, delimiter='\t'))
    spatial = trees()
    traditional = traditional_forms()
    if args.inspect:
        # Keep the hand-built extensions out of training when testing existing records.
        available = Engine(merged, spatial, traditional)
        original = Engine(base, spatial, traditional)
        for ch in args.inspect:
            engine = original if ch in merged else available
            try:
                plan = engine.predict(ch)
            except Unsupported as exc:
                print(json.dumps({'hanzi': ch, 'reason': str(exc)}, ensure_ascii=False))
                continue
            result = {
                'hanzi': ch,
                'ids': packs.tree_text(spatial[ch]),
                'parts': [
                    {'component': p.label, 'donor': p.donor, 'box': box, 'indices': p.indices}
                    for p, box in plan.parts
                ],
                'order': plan.order,
            }
            print(json.dumps(result, ensure_ascii=False))
        return
    if not args.rime:
        parser.error('provide --rime for benchmarking')
    reference = read_rime(args.rime)
    out = args.output
    out.mkdir(parents=True, exist_ok=True)
    dev = {c: r for c, r in base.items() if not test_set(c)}
    inputs = [
        args.rime,
        build.HERE / 'characters.tsv',
        codec.SOURCE,
        packs.source('ids/IDS.TXT'),
        packs.source('unihan/Unihan.zip'),
    ]
    if args.gif and not args.dev:
        inputs += [
            args.gif,
            *(HERE.parents[1] / 'out' / f'{name}.db' for name in ('mandarin', 'cantonese')),
        ]
    summary = {'sha256': {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in inputs}}
    if args.dev:
        datasets = [('dev', dev, dev)]
    else:
        datasets = [
            ('heldout', dev, {c: r for c, r in base.items() if test_set(c)}),
            ('all', base, merged),
        ]
    for name, donors, targets in datasets:
        engine = Engine(donors, spatial, traditional)
        summary[name] = {}
        for v in args.versions:
            metrics, rows = evaluate(engine, targets, reference, int(v), args.dev)
            summary[name][v] = metrics
            write_rows(out / f'{name}-{v}.tsv', rows)
    if args.gif and not args.dev:
        from external import inventory, study

        engine = Engine(merged, spatial, traditional)
        codes = Codes(merged, reference)
        summary['dictionary'], rows = inventory(
            engine, headwords(), reference, codes, packs.load_unihan()[1]
        )
        write_rows(out / 'missing.tsv', rows)
        checks, cuts = study(engine, codes, reference, args.gif, build, codec, out)
        write_rows(out / 'comparisons.tsv', checks)
        write_rows(out / 'gif.tsv', cuts)
        summary['commons'] = {'strokes': len(cuts), 'same': sum(c['blind_same'] for c in cuts)}
    print('Results written to', out)
    (out / ('dev.json' if args.dev else 'results.json')).write_text(
        json.dumps(summary, indent=2) + '\n'
    )


if __name__ == '__main__':
    main()
