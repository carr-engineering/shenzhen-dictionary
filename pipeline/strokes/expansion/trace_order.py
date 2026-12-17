"""Propose Chinese orderings of pen trajectories and test independently.

An input drawing may use a different stroke order. Solve an assignment
against the attested five-way sequences before using the fine comparator.
"""

import argparse
import json
import math
from collections import Counter
from itertools import combinations, pairwise
from pathlib import Path

import numpy as np
from blocks import normalize
from consensus import FontCheck
from corrections import feature_matches
from correspondence import separate
from crosscheck import Comparator, number
from generate import digest, save_json
from pen import style
from quality import classes, ink
from references import HERE, Inputs, benchmark, build
from scipy.optimize import linear_sum_assignment
from skeleton import names
from spatial_check import Relations
from template_check import resolve
from trajectory import draw, grouped
from viewer import load


def joins(initial, n):
    extra = len(initial) - n
    if extra < 0 or extra > 4:
        return
    if extra == 0:
        yield initial
        return
    candidates = []
    for j, (a, b) in enumerate(pairwise(initial)):
        u, v = a[-1], b[0]
        # Left falls ending at a rounded turn may stop just short of the
        # next leg's start. Preserve ordinary crossings as separate strokes.
        radius = (
            9 if (u.end, v.start) in ((7, 0), (7, 7)) and u.kind in (2, 6) and v.kind in (2, 6) else 2
        )
        if math.dist(u.points[-1], v.points[0]) > radius:
            continue
        if (u.end, v.start) in ((7, 7), (7, 0), (13, 0), (13, 32)):
            candidates.append(j)
    for selected in combinations(candidates, extra):
        groups = []
        for i, g in enumerate(initial):
            if i - 1 in selected:
                groups[-1].extend(g)
            else:
                groups.append(list(g))
        yield groups


def types(group, line):
    options = classes(line)
    seg = group[-1]
    (x, y), (u, v) = line[0], line[-1]
    if len(group) > 1 and (group[0].end, seg.start) in ((7, 7), (7, 0), (13, 0), (13, 32), (13, 2)):
        return '5'
    if (
        len(group) == 1
        and seg.kind in (2, 6)
        and seg.start == 7
        and seg.end in (0, 8)
        and y > v
        and (u > x or seg.end == 8)
    ):
        return '4'
    if seg.kind == 7 and seg.end == 7 and u < x and y > v:
        return '3'
    if feature_matches('竖', line) and '2' not in options:
        options += '2'
    if feature_matches('平捺', line) and '4' not in options:
        options += '4'
    return options


def assign(code, possibilities):
    n = len(code)
    if n != len(possibilities):
        return
    cost = np.array(
        [
            [
                (abs(i - j) + 0.15 * opts.index(k)) if k in opts else 1e6
                for j, opts in enumerate(possibilities)
            ]
            for i, k in enumerate(code)
        ]
    )
    rows, cols = linear_sum_assignment(cost)
    if np.max(cost[rows, cols]) > 1e5:
        return
    # The code cannot order members of the same class. Keep their original
    # order stable and require independent confirmation of their positions.
    available = {
        k: iter(sorted(int(j) for i, j in enumerate(cols) if code[i] == k)) for k in set(code)
    }
    return [next(available[k]) for k in code]


def groupings(shapes, key, initial, n):
    for groups in joins(initial, n):
        yield groups, {}
    if len(initial) > n:
        normalized = normalize(shapes, key)
        if normalized:
            blocks, indices = normalized
            for groups in joins(blocks, n):
                parts = []
                at = 0
                for group in groups:
                    remaining = len(group)
                    ids = []
                    while remaining > 0:
                        ids.extend(indices[at])
                        remaining -= len(blocks[at])
                        at += 1
                    parts.append(ids)
                yield groups, {'segments': parts}


def variants(inputs, ch):
    seen = set()
    codes = [c for c in inputs.refs.get(ch, ()) if not inputs.wu.get(ch) or c in inputs.wu[ch]]
    for key in names(ch):
        try:
            segments = inputs.shapes.read(key)
        except ValueError:
            continue
        if segments in seen:
            continue
        seen.add(segments)
        initial = grouped(segments)
        for code in codes:
            for groups, extra in groupings(inputs.shapes, key, initial, len(code)):
                try:
                    raw = draw(segments, groups)
                except ValueError:
                    continue
                options = [types(g, m) for g, m in zip(groups, raw['medians'])]
                order = assign(code, options)
                if order is None:
                    continue
                rec = dict(raw)
                for field in ('medians', 'strokes'):
                    rec[field] = [raw[field][j] for j in order]
                yield (
                    style(rec, [groups[j] for j in order]),
                    {
                        'key': key,
                        'code': code,
                        'order': order,
                        'groups': list(map(len, groups)),
                        **extra,
                    },
                )


def stroke_tags(group, line):
    """Independently recover fine features from KAGE terminal and turn forms."""
    end = group[-1].end
    first = group[0]
    dx = line[-1][0] - line[0][0]
    dy = line[0][1] - line[-1][1]
    if len(group) > 1:
        if first.end == 13:
            if end == 4:
                return {'竖折折钩', '竖折撇'}
            if end == 7:
                return {'竖提', '竖折撇'}
            return {'竖折', '竖折折', '竖弯'}
        if first.end == 2:
            if end == 5:
                return {'横折弯钩', '横折斜钩', '横斜钩'}
            if end == 4:
                if len(group) == 3 and group[1].end == 7:
                    return {'横撇弯钩'}
                return {'横折钩', '横折折折钩'}
            if end == 7:
                return {'横钩', '横撇', '横折折撇'}
            if end == 0:
                if len(group) == 2 and group[1].kind == 1:
                    return {'横折'}
                return {'横折弯', '横折折', '横撇弯钩', '横折折折'}
            return {'横折', '横折折折'}
        if first.end == 7:
            return {'撇点', '撇折'}
    if end == 4:
        return {'竖钩', '弯钩'}
    if end == 5:
        return {'竖弯钩', '斜钩', '卧钩'}
    if first.kind == 1:
        if abs(dx) > abs(dy):
            return {'横', '提'} if dy <= 0 else {'横'}
        return {'竖', '点'} if first.end == 32 else {'竖'}
    if end == 7:
        if dx > 0 and dy < 0:
            # Under the Chinese five-way convention a rising baseline
            # can be called 横 or 提 by different positional models.
            return {'提'}
        if first.kind == 7:
            return {'撇', '平撇'}
        return {'撇', '平撇', '点'}
    if end == 8:
        return {'点', '平点', '捺'}
    if end == 0 and first.start == 7:
        return {'捺', '平捺', '平点'}
    if first.kind in (3, 4):
        return {'竖弯', '竖折', '横折弯', '横折'}
    return set()


def recover(shapes, plan):
    initial = grouped(shapes.read(plan['key']))
    valid = next(
        g
        for g, extra in groupings(shapes, plan['key'], initial, len(plan['order']))
        if list(map(len, g)) == plan['groups'] and extra.get('segments') == plan.get('segments')
    )
    return [valid[j] for j in plan['order']]


class TraceCheck:
    def __init__(self, inputs):
        self.inputs = inputs
        self.comp = Comparator(inputs.babel.parent / 'chai.tgz')
        self.rel = Relations(self.comp)
        self.font = FontCheck(inputs.babel)

    def verify(self, ch, rec, spec):
        code = spec['code']
        try:
            features = self.comp.expand(ch, 'G')
        except (ValueError, IndexError, KeyError, RecursionError):
            return
        if ''.join(map(number, features)) != code:
            return
        result = self.rel.check(ch, rec['medians'])
        if not result or result[1]:
            return
        groups = recover(self.inputs.shapes, spec)
        tags = [stroke_tags(g, m) for g, m in zip(groups, rec['medians'])]
        # Keep the distinction where the model describes all rises as 提.
        # If it also labels a rise 横, the fine type no longer resolves that
        # pair. Require position or component membership to disambiguate it.
        if '提' not in features or any(f == '横' and t == {'提'} for f, t in zip(features, tags)):
            tags = [{'提', '横'} if t == {'提'} else t for t in tags]
        if any(f not in tag for f, tag in zip(features, tags)):
            return
        unresolved = [
            (i, j) for i, j in result[2] if features[i] in tags[j] and features[j] in tags[i]
        ]
        unmatched = separate(self.comp, ch, self.inputs.shapes, spec, groups, unresolved)
        membership = len(unresolved) - len(unmatched)
        rest, templates = resolve(self.inputs, self.comp, ch, rec['medians'], code, unmatched)
        if ink(rec):
            return
        font = self.font.match(ch, rec)
        if not font or font[0] > 4.25 or font[1] > 12:
            return
        return {
            'pairs': result[0],
            'distinct': len(result[2]) - len(unresolved),
            'unknown': len(rest),
            'membership': membership,
            **(
                {'templates': templates, 'template_pairs': len(unmatched) - len(rest)}
                if templates
                else {}
            ),
            'babel': font,
            'moved': sum(i != j for i, j in enumerate(spec['order'])),
            'wu': code in self.inputs.wu.get(ch, ()),
        }

    def find(self, ch):
        for record, spec in variants(self.inputs, ch):
            proof = self.verify(ch, record, spec)
            if proof:
                yield record, spec, proof


def test(inputs, folder, release):
    check = TraceCheck(inputs)
    old = load(release)['records']
    counts = Counter()
    results = {}
    diffs = {}
    output = {}
    for sample, chars in [
        ('dictionary', inputs.gaps - old.keys()),
        ('heldout', {c for c in inputs.base if benchmark.test_set(c)}),
        ('other', {c for c in inputs.base if not benchmark.test_set(c)}),
    ]:
        counts = Counter()
        totals = Counter()
        for ch in sorted(chars):
            counts['targets'] += 1
            choices = list(check.find(ch))
            if not choices:
                continue
            rec, plan, proof = min(
                choices, key=lambda z: (z[2]['unknown'], z[2]['moved'], z[2]['babel'][0])
            )
            status = 'partial' if proof['unknown'] else 'complete'
            if not proof['wu']:
                status += '-single'
            status += '-reordered' if proof['moved'] else '-stable'
            counts[status] += 1
            if sample == 'dictionary':
                output[ch] = rec
                results[ch] = {
                    'plan': plan,
                    'evidence': proof,
                    'sha256': digest(rec),
                    'status': status,
                }
            else:
                gold = inputs.base[ch]['medians']
                if len(gold) != len(plan['order']):
                    totals[status + '-count'] += 1
                    diffs[ch] = 'count'
                else:
                    order, _dist = benchmark.align(rec['medians'], gold)
                    if order == list(range(len(gold))):
                        totals[status + '-aligned'] += 1
                    else:
                        diffs[ch] = order
        print(sample, counts, totals, flush=True)
        if sample == 'dictionary':
            save_json(folder / 'traces.json.gz', output)
            (folder / 'trace-index.json').write_text(
                json.dumps(results, ensure_ascii=False, sort_keys=True)
            )
        (folder / (sample + '-trace.json')).write_text(
            json.dumps({'counts': counts, 'totals': totals}, indent=2) + '\n'
        )
    (folder / 'trace-differences.json').write_text(json.dumps(diffs, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--folder', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    parser.add_argument('--release', type=Path, default=HERE / 'released.json.gz')
    args = parser.parse_args()
    test(Inputs(args.animator, args.sources), args.folder, args.release)
