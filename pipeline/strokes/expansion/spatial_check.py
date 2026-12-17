"""Independent tests of the relative positions of repeated strokes.

The comparison data stay in memory. Only the number of validated relations
and test outcomes belong in the release evidence.
"""

from functools import lru_cache
from itertools import combinations

from crosscheck import explicit_interleave, merge, number


def center(stroke):
    """Center of the control-point box of a comparison stroke, in writing coordinates."""
    x, y = stroke['start']
    xs, ys = [x], [y]
    for curve in stroke['curveList']:
        op = curve['command']
        values = curve['parameterList']
        if op == 'h':
            x += values[0]
        elif op == 'v':
            y += values[0]
        elif op in ('c', 'z'):
            xs.extend(x + v for v in values[::2])
            ys.extend(y + v for v in values[1::2])
            x += values[-2]
            y += values[-1]
        else:
            raise ValueError('unsupported comparison curve')
        xs.append(x)
        ys.append(y)
    return ((max(xs) + min(xs)) / 2, (max(ys) + min(ys)) / 2)


class Relations:
    def __init__(self, comparator):
        self.comparator = comparator
        self.structure = lru_cache(maxsize=131072)(self.structure)

    def structure(self, ch, region):
        """For each stroke, keep the full path and the primitive position."""
        node = self.comparator.model(ch, region)
        if not explicit_interleave(node):
            raise ValueError('ambiguous component')
        if node['type'] == 'identity':
            return self.structure(node['source'], region)
        if 'strokes' in node:
            result = []
            for s in node['strokes']:
                if s['feature'] == 'reference':
                    points = self.structure(node['source'], region)[s['index']]
                    result.append(points)
                else:
                    result.append((center(s),))
            return tuple(result)
        children = []
        for i, c in enumerate(node['operandList']):
            children.append([((node['operator'], i),) + item for item in self.structure(c, region)])
        return merge(children, node.get('order'))

    def check(self, ch, lines, region='G'):
        try:
            structure = self.structure(ch, region)
            code = ''.join(map(number, self.comparator.expand(ch, region)))
        except (KeyError, IndexError, ValueError, RecursionError):
            return None
        if len(lines) != len(code) or len(code) != len(structure):
            return None
        return check_relations(structure, code, lines)


def relation(a, b):
    for (x, i), (y, j) in zip(a[:-1], b[:-1]):
        if x != y:
            return None
        if i == j:
            continue
        if x in '⿰⿲':
            return 0, j - i
        if x in '⿱⿳':
            return 1, j - i
        return None
    # A projected subcomponent and a newly drawn stroke in a derived
    # model may use different local coordinate systems.
    if len(a) != len(b):
        return None
    dx, dy = (v - u for u, v in zip(a[-1], b[-1]))
    if max(abs(dx), abs(dy)) < 12:
        return None
    return (0, dx) if abs(dx) > abs(dy) else (1, dy)


def check_relations(structure, code, lines):
    positions = []
    for points in lines:
        xs, ys = zip(*points)
        positions.append(((max(xs) + min(xs)) / 2, -(max(ys) + min(ys)) / 2))
    checked = 0
    unresolved = []
    failures = []
    for i, j in combinations(range(len(code)), 2):
        if code[i] != code[j]:
            continue
        rule = relation(structure[i], structure[j])
        if rule is None:
            unresolved.append((i, j))
            continue
        axis, expected = rule
        actual = positions[j][axis] - positions[i][axis]
        if abs(actual) < 5 or actual * expected <= 0:
            failures.append((i, j))
        checked += 1
    return checked, failures, unresolved


def negative_controls(inputs):
    """Perturb every pair in records with a complete consistent position model."""
    from collections import Counter

    from crosscheck import Comparator
    from references import benchmark

    ref = Comparator(inputs.babel.parent / 'chai.tgz')
    rel = Relations(ref)
    stats = {'heldout': Counter(), 'other': Counter()}
    for ch, record in inputs.base.items():
        lines = record['medians']
        result = rel.check(ch, lines)
        counts = stats['heldout' if benchmark.test_set(ch) else 'other']
        counts['records'] += 1
        if result is None or not result[0] or result[1] or result[2]:
            continue
        code = ''.join(map(number, ref.expand(ch, 'G')))
        if code not in inputs.refs.get(ch, ()):
            continue
        counts['eligible'] += 1
        for i, j in combinations(range(len(lines)), 2):
            if code[i] != code[j]:
                continue
            changed = lines[:]
            changed[i], changed[j] = changed[j], changed[i]
            counts['swaps'] += 1
            if rel.check(ch, changed)[1]:
                counts['detected'] += 1
    return stats


if __name__ == '__main__':
    import argparse
    import json
    from pathlib import Path

    from references import Inputs, build

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--folder', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    args = parser.parse_args()
    results = negative_controls(Inputs(args.animator, args.sources))
    args.folder.mkdir(exist_ok=True, parents=True)
    (args.folder / 'negative-controls.json').write_text(json.dumps(results, indent=2) + '\n')
    print(results)
