"""Finite hypotheses for repeated classes in characters with an ambiguous order."""

import argparse
import json
from collections import Counter
from itertools import combinations
from pathlib import Path

import numpy as np
from generate import digest, save_json
from references import HERE, Inputs, benchmark, build
from scipy.optimize import linear_sum_assignment
from trace_order import TraceCheck, recover, stroke_tags, variants
from viewer import load


def hypotheses(original, lines, code):
    """Realign to the previous donor draft or move one repeated group."""
    n = len(code)
    idx = np.arange(n)
    if original and len(original) == n:
        paths = np.stack([benchmark.sample(m) for m in lines])
        native = np.stack([benchmark.sample(m) for m in original])
        costs = np.linalg.norm(native[:, None] - paths[None, :], axis=3).mean(axis=2)
        impossible = np.array([[k != t for t in code] for k in code])
        for penalty in (0, 40, 80):
            _, perm = linear_sum_assignment(
                costs + 10000 * impossible + penalty * np.abs(idx[:, None] - idx[None, :])
            )
            yield perm.tolist()
    for k in '12345':
        positions = [i for i, v in enumerate(code) if v == k]
        for i, j in combinations(range(len(positions)), 2):
            a, b = positions[i], positions[j]
            perm = idx.copy()
            perm[a], perm[b] = b, a
            yield perm.tolist()
            if j > i + 1:
                for step in (1, -1):
                    perm = idx.copy()
                    select = positions[i : j + 1]
                    perm[select] = np.roll(select, step)
                    yield perm.tolist()
    for width in (2, 3, 4):
        for i in range(n - width):
            for j in range(i + width, n - width + 1):
                if code[i : i + width] != code[j : j + width]:
                    continue
                perm = idx.tolist()
                perm[i : i + width], perm[j : j + width] = perm[j : j + width], perm[i : i + width]
                yield perm


def reorder(record, spec, permutation):
    code = spec['code']
    if sorted(permutation) != list(range(len(code))) or ''.join(code[i] for i in permutation) != code:
        raise ValueError('incompatible permutation')
    rec = dict(record)
    for field in ('medians', 'strokes', 'strokeComponents'):
        rec[field] = [record[field][i] for i in permutation]
    decision = dict(spec, order=[spec['order'][i] for i in permutation], permutation=permutation)
    return rec, decision


def candidates(check, ch, original):
    try:
        features = check.comp.expand(ch, 'G')
    except (KeyError, IndexError, ValueError, RecursionError):
        return
    from crosscheck import number

    code = ''.join(map(number, features))
    seen = set()
    for rec, spec in variants(check.inputs, ch):
        if spec['code'] != code:
            continue
        groups = recover(check.inputs.shapes, spec)
        tags = [stroke_tags(g, m) for g, m in zip(groups, rec['medians'])]
        for p in hypotheses(original, rec['medians'], code):
            key = (
                spec['key'],
                tuple(spec['groups']),
                tuple(map(tuple, spec.get('segments', []))),
                tuple(p),
            )
            if key in seen:
                continue
            seen.add(key)
            if all(i == j for i, j in enumerate(p)):
                continue
            if any(
                features[i] not in tags[j] and not (features[i] == '横' and '提' in tags[j])
                for i, j in enumerate(p)
            ):
                continue
            record, plan = reorder(rec, spec, p)
            proof = check.verify(ch, record, plan)
            if proof and not proof['unknown']:
                yield record, plan, proof


def run(inputs, folder, release):
    check = TraceCheck(inputs)
    live = load(release)['records']
    previous = load(folder / 'drafts.json.gz')
    index = json.loads((folder / 'trace-index.json').read_text())
    totals = Counter()
    choices = {}
    data = {}
    for c in sorted(inputs.gaps - live.keys()):
        if index.get(c, {}).get('status', '').startswith('complete'):
            continue
        options = list(candidates(check, c, previous[c]['medians']))
        if not options:
            continue
        totals['proposed'] += 1
        if len({digest(rec) for rec, _, _ in options}) > 1:
            totals['ambiguous'] += 1
            continue
        rec, plan, evidence = options[0]
        data[c] = rec
        choices[c] = {
            'sha256': digest(rec),
            'plan': plan,
            'evidence': evidence,
            'status': 'complete-correction',
        }
    print(totals, len(choices), flush=True)
    folder = folder / 'alternatives'
    folder.mkdir(exist_ok=True)
    save_json(folder / 'traces.json.gz', data)
    (folder / 'trace-index.json').write_text(json.dumps(choices, ensure_ascii=False, sort_keys=True))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--folder', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    parser.add_argument('--release', type=Path, default=HERE / 'released.json.gz')
    args = parser.parse_args()
    run(Inputs(args.animator, args.sources), args.folder, args.release)
