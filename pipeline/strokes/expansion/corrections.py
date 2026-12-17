"""Verified donor directions, spatial fitting and documented regional recipes."""

import csv
import itertools
import math
from functools import lru_cache
from pathlib import Path

from compose import Plan
from quality import best_code, classes, ink


@lru_cache(maxsize=1)
def reviewed():
    overrides = {}
    with Path(__file__).with_name('donor-checks.tsv').open(encoding='utf-8') as f:
        for r in csv.DictReader(f, delimiter='\t'):
            for i in r['strokes'].split(','):
                key = (r['donor'], int(i) - 1)
                if key in overrides or not r['reason']:
                    raise ValueError(key)
                overrides[key] = r['class']
    return overrides


def preserved(src, dst):
    # A positive diagonal transform can flatten a dot. Verify each stored
    # segment keeps its direction within the error of integer rounding.
    if len(src) != len(dst):
        return False
    for (a, b), (c, d) in zip(itertools.pairwise(src), itertools.pairwise(dst)):
        if any((x - y) * (u - v) < 0 for x, y, u, v in zip(a, b, c, d)):
            return False
    return math.dist(dst[0], dst[-1]) >= 8


def reconcile(engine, plan, record, row):
    """Recheck apparent direction failures in the donor's original coordinates.

    Require a complete projected code matching the selected target, including
    positions outside the flagged strokes. Do not waive an unknown donor.
    """
    if not row['errors']:
        return
    refs = engine.inputs.refs
    projected = []
    for part, _ in plan.parts:
        if part.donor not in engine.inputs.base:
            return
        code, _ = best_code(engine.corpus[part.donor]['medians'], refs.get(part.donor, ()))
        if not code:
            return
        projected.append(''.join(code[i] for i in part.indices))
    if ''.join(projected[i][j] for i, j in plan.order) != row['code']:
        return
    resolved = []
    for k in row['errors']:
        i, j = plan.order[k]
        part = plan.parts[i][0]
        idx = part.indices[j]
        original = engine.corpus[part.donor]['medians'][idx]
        kind = row['code'][k]
        if kind not in classes(original) and reviewed().get((part.donor, idx)) != kind:
            continue
        if preserved(original, record['medians'][k]):
            resolved.append(k)
    if resolved:
        row['donor_confirmed'] = resolved
        row['errors'] = [k for k in row['errors'] if k not in resolved]
        if not row['errors']:
            row['flags'].remove('order')


def refit(engine, ch, plan, render):
    """Fit the contents to the actual ink of an enclosing donor."""
    op, _labels = engine.trees[ch]
    if op not in '⿴⿵⿶⿷⿸⿹⿺' or len(plan.parts) != 2:
        return None
    part, box = plan.parts[1]
    # Move away from the sides occupied by the frame, retaining the open
    # edges. Choose the smallest adjustment that removes all ink contact.
    for inset in (12, 24, 36, 48, 64, 80):
        sides = {
            '⿴': 'lrtb',
            '⿵': 'lrt',
            '⿶': 'lrb',
            '⿷': 'ltb',
            '⿸': 'lt',
            '⿹': 'rt',
            '⿺': 'lb',
        }[op]
        rect = tuple(
            v + (1 if i % 2 == 0 else -1) * (inset if side in sides else 0)
            for i, (v, side) in enumerate(zip(box, 'lrtb'))
        )
        if min(rect[1] - rect[0], rect[3] - rect[2]) < 150:
            return None
        adjusted = Plan([plan.parts[0], (part, rect)], plan.order)
        fitted = render(adjusted)
        if not ink(fitted):
            return adjusted, fitted
    return None


def feature_matches(feature, line):
    """Additional geometry tests for fine stroke types after independent identification."""
    xs, ys = zip(*line)
    w, h = max(xs) - min(xs), max(ys) - min(ys)
    dx, dy = xs[-1] - xs[0], ys[0] - ys[-1]
    length = sum(math.dist(a, b) for a, b in itertools.pairwise(line))
    if length < 10:
        return False
    if feature == '竖':
        # A small left slant in an upright, e.g. the right upright of 艹.
        return dy > 0.88 * h and h > 1.85 * w and abs(dx) < 0.39 * h and dy > 0.77 * length
    if feature == '平捺':
        # The broad, shallow final sweep of walking radicals.
        return (
            dx > 300
            and 0.03 * dx < dy < 0.42 * dx
            and 0.09 * dx < h < 0.5 * dx
            and dx > 0.80 * length
        )
    if feature == '点':
        return dy > 0 and length <= 190 and h > w * 1.4 and dy > 0.80 * length
    if feature in ('撇点', '撇折'):
        bend = xs.index(min(xs))
        return (
            0 < bend < len(xs) - 1
            and xs[0] - xs[bend] > 0.20 * w
            and xs[-1] - xs[bend] > 0.50 * w
            and ys[0] - ys[bend] > 0.50 * h
        )
    if feature in ('横折', '横折钩'):
        return (
            h > 35
            and w > 35
            and any(
                x >= max(xs) - w * 0.20
                and y >= max(ys) - h * 0.15
                and x - xs[0] >= w * 0.75
                and y - ys[-1] > h * 0.55
                for x, y in line
            )
        )
    return False


def fine_confirmation(engine, ch, row, plan, comparator, match):
    if (
        match not in ('exact', 'equivalent', 'nested')
        or 'order' not in row['flags']
        or not row['errors']
    ):
        return row
    if row['code'] not in engine.inputs.wu.get(ch, ()):
        return row
    kinds = comparator.expand(ch, 'G')
    for k in row['errors']:
        i, j = plan.order[k]
        part = plan.parts[i][0]
        line = engine.corpus[part.donor]['medians'][part.indices[j]]
        if not feature_matches(kinds[k], line):
            return row
    return dict(row, flags=[f for f in row['flags'] if f != 'order'], confirmed=row['errors'])


@lru_cache(maxsize=1)
def permutations():
    rules = {}
    with Path(__file__).with_name('donor-order.tsv').open(encoding='utf-8') as f:
        for r in csv.DictReader(f, delimiter='\t'):
            donor, code = r['donor'], r['code']
            order = list(range(len(code)))
            start = int(r['start']) - 1
            relative = [int(k) - 1 for k in r['order'].split(',')]
            if (
                donor in rules
                or not r['reason']
                or start < 0
                or start + len(relative) > len(order)
                or sorted(relative) != list(range(len(relative)))
            ):
                raise ValueError(f'{donor} invalid permutation')
            order[start : start + len(relative)] = [start + i for i in relative]
            rules[donor] = (tuple(order), code)
    return rules


def corrected_corpus(inputs, corpus):
    """Reorder complete stroke tuples in a copy of the training pool only."""
    output = corpus.copy()
    for donor, (order, code) in permutations().items():
        if donor not in corpus:
            continue
        src = corpus[donor]
        if (
            code not in inputs.refs[donor]
            or code not in inputs.wu[donor]
            or len(src['medians']) != len(order)
        ):
            raise ValueError(f'{donor} unconfirmed order')
        output[donor] = dict(
            src,
            **{
                key: [src[key][i] for i in order]
                for key in ('medians', 'strokes', 'strokeComponents')
            },
        )
        # The moved strokes must themselves support the destination types.
        for j, i in enumerate(order):
            if i == j:
                continue
            if code[j] not in classes(src['medians'][i]) and reviewed().get((donor, j)) != code[j]:
                raise ValueError(f'{donor} stroke {i + 1} incompatible with {j + 1}')
    return output


def original_indices(plan):
    """Expose the physical indices in the upstream file for replay and attribution."""
    result = {}
    for k, (part, _) in enumerate(plan.parts):
        if part.donor not in permutations():
            continue
        order, _ = permutations()[part.donor]
        indices = tuple(order[j] for j in part.indices)
        if indices != part.indices:
            result[str(k)] = indices
    return result
