"""Confirm ordered artwork against a separately reconstructed set of pen paths."""

import argparse
import json
from collections import Counter
from pathlib import Path

import numpy as np
from consensus import FontCheck
from generate import digest
from quality import best_code, ink
from references import HERE, Inputs, benchmark, build
from scipy.optimize import linear_sum_assignment
from trace_order import TraceCheck, variants
from viewer import load


def compare(lines, other):
    # Assignment is blind to sequence. Sort the candidates to remove order
    # even from tie-breaking, then restore indices for the identity test.
    if len(lines) != len(other):
        return
    a = np.stack([benchmark.sample(line) for line in lines])
    ids = sorted(range(len(other)), key=other.__getitem__)
    b = np.stack([benchmark.sample(other[j]) for j in ids])
    costs = np.linalg.norm(a[:, None] - b[None, :], axis=3).mean(axis=2)
    rows, cols = linear_sum_assignment(costs)
    if any(i != ids[j] for i, j in zip(rows, cols)):
        return
    errors = costs[rows, cols]
    if errors.mean() > 85 or errors.max() > 165:
        return
    # A line's distance to its paired stroke should be small compared to
    # that stroke's length, including when a dot is next to a longer line.
    lengths = np.linalg.norm(np.diff(a, axis=1), axis=2).sum(axis=1)
    if any(errors > 80 + lengths * 0.33):
        return
    return [round(float(errors.mean()), 2), round(float(errors.max()), 2)]


def verify(check, ukai, ch, record, code):
    inputs = check.inputs
    if code not in inputs.refs.get(ch, ()) or inputs.wu.get(ch) and code not in inputs.wu[ch]:
        return
    z = check.rel.check(ch, record['medians'])
    if not z or z[1]:
        return
    if ink(record):
        return
    b = check.font.match(ch, record)
    if b and b[0] <= 4.25 and b[1] <= 12:
        font = {'babel': b}
    else:
        u = ukai.match(ch, record)
        if not u or u[0] > 3.5 or u[1] > 10:
            return
        font = {'ukai': u}
    for alt, plan in variants(inputs, ch):
        if code != plan['code']:
            continue
        costs = compare(record['medians'], alt['medians'])
        if not costs:
            continue
        evidence = check.verify(ch, alt, plan)
        if not evidence:
            continue
        # No unverified cross-class or same-class reorder is allowed.
        # A stable order with a partially specified geometry is reported
        # separately from cases with every same-class pair resolved.
        if evidence['unknown'] and evidence['moved']:
            continue
        return dict(reference=plan, checks=evidence, distance=costs, **font)


def measure(inputs, folder, release):
    check = TraceCheck(inputs)
    uk = FontCheck(inputs.ukai)
    original = load(release)['records']
    drafts = load(folder / 'drafts.json.gz')
    ledger = load(folder / 'ledger.json.gz')
    accepted = {}
    for group in ('pending', 'ZhHans', 'ZhHant', 'Ja'):
        stats = Counter()
        examples = []
        if group == 'pending':
            pool = {c: r for c, r in drafts.items() if c not in original}
        else:
            pool = {
                c: r for c, r in inputs.acjk[group].items() if c in inputs.base and c in inputs.refs
            }
        for c, record in sorted(pool.items()):
            if group == 'pending':
                row = ledger[c]
                if 'skeleton' in row['flags']:
                    continue
                code = row['code']
            else:
                code = best_code(record['medians'], inputs.refs[c])[0]
            stats['total'] += 1
            proof = verify(check, uk, c, record, code)
            if not proof:
                continue
            policy = 'stable' if proof['checks']['unknown'] else 'full'
            stats[policy] += 1
            if group == 'pending':
                accepted[c] = dict(sha256=digest(record), policy=policy, **proof)
            else:
                gold = inputs.base[c]['medians']
                if len(gold) != len(code):
                    stats[policy + '_different_count'] += 1
                elif benchmark.align(record['medians'], gold)[0] == list(range(len(code))):
                    stats[policy + '_aligned'] += 1
                else:
                    examples.append(c)
        print(group, stats, ''.join(examples[:45]), flush=True)
        if group == 'pending':
            (folder / 'paired.json').write_text(json.dumps(accepted, ensure_ascii=False))
        else:
            (folder / (group + '-paired.json')).write_text(
                json.dumps({'counts': stats, 'differences': examples}, ensure_ascii=False, indent=2)
                + '\n'
            )


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--folder', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    parser.add_argument('--release', type=Path, default=HERE / 'released.json.gz')
    args = parser.parse_args()
    measure(Inputs(args.animator, args.sources), args.folder, args.release)
