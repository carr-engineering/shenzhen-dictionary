"""Position-aware synthesis and explicit stroke dependencies."""

import itertools
import json
import sys
from collections import defaultdict
from functools import cache
from graphlib import TopologicalSorter
from pathlib import Path

from skeleton import bounds, fit, names

# Allow direct execution from a standalone tools tree.
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'experiment'))

from engine import ALIASES, Engine, Part, Plan, Unsupported

EXCEPTIONS = json.loads(Path(__file__).with_name('exceptions.json').read_text(encoding='utf-8'))


def dependencies(op, outer, groups, *, ch='', labels=()):
    """Write earlier strokes of a component first, with specific gaps for insertions."""
    if not groups or not all(groups):
        raise ValueError('empty component')
    edges = {s: set(group[i - 1 : i]) for group in groups for i, s in enumerate(group)}
    if len(edges) != sum(map(len, groups)):
        raise ValueError('duplicate occurrence')
    if ch in EXCEPTIONS:
        special = EXCEPTIONS[ch]
        if special['ids'] != op + ''.join(labels):
            raise Unsupported('changed decomposition')
        offsets = [0] * len(groups)
        order = []
        for i, count in special['runs']:
            order += groups[i][offsets[i] : offsets[i] + count]
            offsets[i] += count
        if offsets != list(map(len, groups)):
            raise Unsupported('changed exception counts')
        return order
    before = len(groups[0])
    if op == '⿶' or (op == '⿺' and outer in ('辶', '廴', '乚')):
        before = 0
    elif op in '⿴⿷' and outer in ('匚', '匸', '囗'):
        before -= 1
    elif op in '⿹⿵' and isinstance(outer, str):
        before = {'丁': 1, '戈': 1, '弋': 1, '戊': 2, '戌': 3}.get(outer, before)
    if not 0 <= before <= len(groups[0]):
        raise Unsupported('invalid split')
    for left, right in itertools.pairwise(groups[1:]):
        edges[right[0]].add(left[-1])
    if before:
        edges[groups[1][0]].add(groups[0][before - 1])
    if before < len(groups[0]):
        edges[groups[0][before]].add(groups[-1][-1])
    return list(TopologicalSorter(edges).static_order())


class Composer(Engine):
    """Extract all labeled occurrences, including partial parent decompositions."""

    def __init__(self, inputs, corpus):
        super().__init__(corpus, inputs.spatial, inputs.traditional)
        self.inputs = inputs
        self.pool = defaultdict(list)
        self.by_role = defaultdict(list)
        for ch, row in sorted(corpus.items()):
            mapping = row['strokeComponents']
            tree = self.trees.get(ch)
            for i, label in enumerate(row['components']):
                part = Part(label, ch, tuple(j for j, k in enumerate(mapping) if k == i))
                if not part.indices:
                    continue
                self.pool[label].append(part)
                if tree and tree[1] == row['components']:
                    self.by_role[label, tree[0], i].append(part)
        self.annotate = cache(self.annotate)
        self.geometry = cache(self.geometry)
        self.candidates = cache(self.candidates)

    def annotate(self, part):
        from quality import best_code, classes

        lines = [self.corpus[part.donor]['medians'][i] for i in part.indices]
        code, _errors = best_code(lines, self.inputs.refs.get(part.label, ()))
        if not code:
            donor = self.corpus[part.donor]
            candidate, _ = best_code(donor['medians'], self.inputs.refs.get(part.donor, ()))
            if candidate:
                code = ''.join(candidate[i] for i in part.indices)
        return code, tuple(classes(line) for line in lines)

    def geometry(self, ch):
        """Native component rectangles from the reference when unambiguous."""
        tree = self.trees.get(ch)
        if not tree or tree[0] not in '⿰⿱':
            return None
        axis = 0 if tree[0] == '⿰' else 2
        for key in names(ch):
            data = self.inputs.shapes.data
            if key not in data:
                continue
            for _ in range(12):
                src = data.get(key, '')
                if '$' in src or not src.startswith('99:0:0:0:0:200:200:'):
                    break
                key = src.split(':')[7]
            items = [s.split(':') for s in data.get(key, '').split('$')]
            if len(items) != 2 or not all(row[0] == '99' for row in items):
                continue
            try:
                boxes = [bounds(fit(self.inputs.shapes.read(r[7]), r)) for r in items]
            except ValueError:
                continue
            boxes.sort(key=lambda b: b[axis] + b[axis + 1])
            a, b = boxes
            if b[axis] - a[axis + 1] < -20 or b[axis + 1] - a[axis] < 110:
                continue
            if any(max(v) > 214 or min(v) < -14 for v in boxes):
                continue
            return [
                tuple(
                    max(22, min(1002, round(t * 5.12 + delta)))
                    for t, delta in zip(box, (-28, 28, -28, 28))
                )
                for box in boxes
            ]

    def candidates(self, label, op, slot):
        """Prefer positional exemplars, preserving regional and stroke-count variants."""
        key = ALIASES.get(label, label)
        native = self.by_role[label, op, slot] or self.normal[key, op, slot]
        singles = [self.standalone(n, '') for n in dict.fromkeys((label, key)) if n in self.corpus]
        pool = native + singles + self.pool[label] + self.pool[key]
        result = []
        seen = set()
        for p in pool:
            if p in seen:
                continue
            seen.add(p)
            result.append(Part(label, p.donor, p.indices))
        return tuple(result)

    def choose(self, label, op, slot, target, version):
        chosen = super().choose(label, op, slot, target, version)
        if chosen:
            return Part(label, chosen.donor, chosen.indices)
        for p in self.candidates(label, op, slot):
            if p.donor != target:
                return p

    def position(self, children, op, target, version, boxes):
        super().position(children, op, target, version, boxes)
        ref = self.geometry(target)
        if ref:
            for i, (native, guide) in enumerate(zip(boxes, ref)):
                # The reference uses a different typeface. Keep the native
                # aspect where it agrees and pull outliers toward the guide.
                boxes[i] = tuple(round((a + b) / 2) for a, b in zip(native, guide))
        axis = 0 if op == '⿰' else 2
        left, right = map(list, boxes)
        if left[axis + 1] + 9 > right[axis]:
            seam = (left[axis + 1] + right[axis]) // 2
            left[axis + 1], right[axis] = seam - 5, seam + 5
        boxes[:] = tuple(left), tuple(right)

    def predict(self, ch, version=5):
        plan = super().predict(ch, version)
        tree = self.trees[ch]
        op, labels = tree
        if len(labels) == len(plan.parts) and all(isinstance(t, str) for t in labels):
            groups = [[(i, j) for j in range(len(p.indices))] for i, (p, _) in enumerate(plan.parts)]
            plan.order = dependencies(op, labels[0], groups, ch=ch, labels=labels)
        return plan

    def matched(self, ch, plan):
        """Try different donors when a known variant needs different internal strokes.

        Keep geometry and inter-component dependencies fixed. Only test direct
        decompositions here. Never infer a new stroke by changing a class label.
        """
        op, labels = self.trees[ch]
        if len(plan.parts) != len(labels) or any(not isinstance(t, str) for t in labels):
            return
        codes = self.inputs.refs.get(ch, ())
        lengths = [len(p.indices) for p, _ in plan.parts]
        if not codes:
            return
        # Include candidates with a four-stroke grass top or double-dot walking radical.
        counts = []
        for i, t in enumerate(labels):
            counts.append(
                sorted(
                    {len(p.indices) for p in self.candidates(t, op, i) if p.donor != ch},
                    key=lambda n: (abs(n - lengths[i]), n),
                )
            )
        from itertools import product

        for sizes in product(*counts):
            for code in codes:
                if len(code) != sum(sizes):
                    continue
                groups = [[(i, j) for j in range(n)] for i, n in enumerate(sizes)]
                try:
                    order = dependencies(op, labels[0], groups, ch=ch, labels=labels)
                except Unsupported:
                    continue
                parts = []
                for i, (old, box) in enumerate(plan.parts):
                    want = ''.join(code[k] for k, (ix, _) in enumerate(order) if ix == i)

                    def score(p, want=want, box=box, old=old):
                        donor, possible = self.annotate(p)
                        if any(k not in a for k, a in zip(want, possible)):
                            return None
                        aspect = self.outline_box(p)
                        w, h = box[1] - box[0], box[3] - box[2]
                        ratio = (aspect[1] - aspect[0]) * h / ((aspect[3] - aspect[2]) * w)
                        return (p != old, donor != want, abs(1 - ratio), p.donor)

                    acceptable = []
                    for p in (old,) + self.candidates(labels[i], op, i):
                        if p.donor == ch or len(p.indices) != sizes[i]:
                            continue
                        rank = score(p)
                        if rank is None:
                            continue
                        acceptable.append((rank, p))
                        if p == old:
                            break
                    if not acceptable:
                        break
                    parts.append((min(acceptable, key=lambda item: item[0])[1], box))
                if len(parts) == len(labels) and parts != plan.parts:
                    yield Plan(parts, order)


def geometry_corpus(inputs):
    # Chinese sources take precedence. Japanese variants are proposals
    # only and must pass separate review before use as approved donors.
    from corrections import corrected_corpus

    return corrected_corpus(
        inputs, inputs.acjk['Ja'] | inputs.acjk['ZhHant'] | inputs.acjk['ZhHans'] | inputs.base
    )
