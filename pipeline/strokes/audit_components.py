"""Offline component audit. Run with expansion/requirements.txt and its pinned reference cache."""
import argparse
import csv
import gzip
import hashlib
import json
import sqlite3
import sys
from collections import Counter, defaultdict
from pathlib import Path

import numpy as np
from scipy.optimize import linear_sum_assignment

import build
import component_data

sys.path.insert(0, str(build.HERE / 'expansion'))
from correspondence import named_parts
from crosscheck import Comparator


def sampled(lines):
    """Sample each directed median at equal distances. Never assume stroke order."""
    out = []
    for line in lines:
        p = np.asarray(line, dtype=float)
        dist = np.r_[0, np.linalg.norm(np.diff(p, axis=0), axis=1).cumsum()]
        if not np.isfinite(p).all() or dist[-1] <= 0:
            raise ValueError('Non-finite or degenerate stroke')
        out.append(np.stack([np.interp(np.linspace(0, dist[-1], 9), dist, axis) for axis in p.T], axis=1))
    return np.stack(out)


def align(src, dst):
    cost = np.linalg.norm(src[:, None] - dst[None, :], axis=-1).mean(axis=-1)
    rows, cols = linear_sum_assignment(cost)
    return cols, cost[rows, cols]


def parts(row):
    return [(l, tuple(i for i, v in enumerate(row['strokeComponents']) if v == k))
            for k, l in enumerate(row['components'])]


def disagreements(groups, other):
    def index(items):
        out = defaultdict(list)
        for label, strokes in items:
            out[label].append(tuple(sorted(strokes)))
        return out
    a, b = index(groups), index(other)
    for l in sorted(a.keys() & b.keys()):
        if sorted(map(len, a[l])) == sorted(map(len, b[l])):
            yield l, sorted(a[l]) == sorted(b[l])


def load(animator):
    sys.path.insert(0, str(animator.resolve() / 'strokes/tools'))
    import generate_stroke_data as codec
    records = build.load_corpus(codec)
    with (build.HERE / 'characters.tsv').open(encoding='utf-8') as f:
        records.update(build.generate(codec, records, csv.DictReader(f, delimiter='\t')))
    approved = component_data.apply_expansion(build.release.read(codec, records))
    build.apply_reviews(codec, records, approved)
    records.update(approved)
    return codec, records


def review_key(row):
    return ' '.join(label + ':' + ','.join(str(i + 1) for i in ix) for label, ix in parts(row)) + (
        ' / ' + (','.join(str(i + 1) for i in row['radStrokes']) or '-'))


def reconcile(flags, records):
    # A change in the flags, ownership, or radical reopens the decision.
    reviews = {}
    for line in (build.HERE / 'components/review.tsv').read_text(encoding='utf-8').splitlines():
        if line.startswith('#'):
            continue
        ch, checks, key, note = line.split('\t')
        if ch in reviews or not note.strip():
            raise ValueError(f'{ch}: invalid comparison review')
        reviews[ch] = checks.split('|'), key
    return sorted(c for c in flags.keys() | reviews.keys()
                  if c not in records or reviews.get(c) != (flags.get(c), review_key(records[c])))


def audit(args):
    codec, records = load(args.animator)
    if args.archive:
        raw = args.archive.read_bytes()
        codec.verify(gzip.decompress(raw) if raw[:2] == b'\x1f\x8b' else raw, records)
    with sqlite3.connect(args.pack.resolve().as_uri() + '?mode=ro', uri=True) as db:
        data = dict(db.execute('select ch, ids from decomp'))
    stats = Counter()
    flags = defaultdict(list)
    comparator = Comparator(args.cache / 'chai.tgz')
    for c, row in records.items():
        component_data.validate(c, row)
        stats['records'] += 1
        stats['strokes'] += len(row['strokes'])
        stats['radicals'] += bool(row['radStrokes'])
        gs = parts(row)
        pts = sampled(row['medians'])
        ids = data.get(c) or ''
        if ids.startswith(('⿰', '⿱', '⿲', '⿳')) and ids[1:] == ''.join(l for l, _ in gs):
            axis = 0 if ids[0] in '⿰⿲' else 1
            centers = [np.median(pts[list(ix), :, axis]) for l, ix in gs]
            stats['axis_compared'] += 1
            if any(d <= 0 for d in np.diff(centers) * (1 - 2 * axis)):
                flags[c].append('check axis')
        try:
            if len(comparator.expand(c, 'G')) != len(pts):
                continue
            other = named_parts(comparator, c)
        except (KeyError, IndexError, ValueError):
            continue
        checks = list(disagreements(gs, other))
        if checks:
            stats['model_compared'] += 1
            for label, ok in checks:
                if not ok:
                    flags[c].append(f'model {label}')
            if all(ok for _, ok in checks):
                stats['model_agreed'] += 1
    # Independently align AnimCJK paths to the actual glyph before comparing assignment.
    from references import FILES
    from acjk import parse, strokes, radical_strokes
    from build_components import load_animcjk
    refs = load_animcjk()
    for lang in ('Hans', 'Hant'):
        name = f'graphicsZh{lang}.txt'
        raw = (args.cache / name).read_bytes()
        if hashlib.sha256(raw).hexdigest() != FILES[name]:
            raise ValueError(f'unexpected reference {name}')
        for line in raw.decode().splitlines():
            if not line.strip():
                continue
            graphic = json.loads(line)
            c, med = graphic['character'], graphic['medians']
            if c not in records or len(med) != len(records[c]['strokes']):
                continue
            text = dict(refs.get(c, [])).get(lang.lower())
            if not text:
                continue
            try:
                tree = parse(text)
                paths = strokes(tree)
                if len(paths) != len(med):
                    continue
                cols, dist = align(sampled(med), sampled(records[c]['medians']))
            except ValueError:
                continue
            stats['alignments'] += 1
            if dist.mean() > 60 or dist.max() > 150:
                stats['inconclusive_alignment'] += 1
                continue
            groups = defaultdict(list)
            for i, chain in enumerate(paths):
                for node in chain:
                    if node.label:
                        groups[node.label, node.identity()].append(int(cols[i]))
            other = [(label, idx) for (label, _), idx in groups.items()]
            checks = list(disagreements(parts(records[c]), other))
            if checks:
                stats['aligned_compared'] += 1
                if all(ok for _, ok in checks):
                    stats['aligned_agreed'] += 1
                for label, ok in checks:
                    if not ok:
                        flags[c].append(f'{lang} {label}')
            rad = sorted(int(cols[i]) for i in radical_strokes(tree))
            if rad:
                stats['aligned_radicals'] += 1
                if rad != records[c]['radStrokes']:
                    flags[c].append(f'{lang} radical')
    args.out.mkdir(parents=True, exist_ok=True)
    pending = reconcile(flags, records)
    report = {'stats': stats, 'review': dict(sorted(flags.items())), 'pending': pending}
    (args.out / 'comparison.json').write_text(json.dumps(report, ensure_ascii=False, indent=2))
    with (args.out / 'counts.tsv').open('w', encoding='utf-8') as f:
        for c, r in sorted(records.items()):
            f.write(f"{c}\t{len(r['strokes'])}\n")
    print(dict(stats), len(flags), 'differences,', len(pending), 'pending')
    if pending:
        raise SystemExit('Recheck comparison decisions for ' + ''.join(pending))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    parser.add_argument('--archive', type=Path)
    parser.add_argument('--pack', type=Path, default=build.ROOT / 'pipeline/out/packs/decomposition.db')
    parser.add_argument('--cache', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--out', type=Path, default=build.ROOT / 'pipeline/out/component-audit')
    audit(parser.parse_args())
