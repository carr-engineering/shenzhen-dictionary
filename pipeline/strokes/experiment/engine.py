"""Experimental IDS scheduler. Inputs are spatial trees and *other* glyphs only."""

import re
from collections import Counter, defaultdict
from dataclasses import dataclass
from functools import lru_cache
from statistics import median

ALIASES = {
    '𥫗': '⺮',
    '𤣩': '王',
    '牜': '牛',
    '𠆢': '人',
    '㇒': '丿',
    '㐅': '乂',
    '⺝': '月',
    '⺼': '月',
    '㇏': '乀',
    '㇑': '丨',
    '㇐': '一',
    '㇔': '丶',
}


def normalized(labels):
    return [ALIASES.get(t, t) if isinstance(t, str) else t for t in labels]


LINEAR = '⿰⿲⿱⿳'
ENCLOSURES = '⿴⿵⿶⿷⿸⿹⿺'
FULL = (50, 974, 50, 974)


class Unsupported(ValueError):
    pass


def schedule(op, outer, children, version=5):
    """Preserve occurrence IDs, including when a frame closes after its contents."""
    if version and op in ENCLOSURES:
        outside, inside = children
        if version >= 3 and isinstance(outer, str):
            cut = {'丁': 1, '戈': 1, '弋': 1, '戊': 2, '戌': 3}.get(outer)
            if cut and op in '⿵⿹':
                return outside[:cut] + inside + outside[cut:]
        if op == '⿶' or (op == '⿺' and outer in ('辶', '廴')):
            return inside + outside
        if outer in ('囗', '匚', '匸'):
            return outside[:-1] + inside + outside[-1:]
    return [stroke for group in children for stroke in group]


@dataclass(frozen=True)
class Part:
    label: str
    donor: str
    indices: tuple


@dataclass
class Plan:
    parts: list
    order: list  # (occurrence, stroke within occurrence)


def split(box, op, weights, gap=12):
    axis = 0 if op in '⿰⿲' else 2
    start, end = box[axis : axis + 2]
    unit = (end - start - gap * (len(weights) - 1)) / sum(weights)
    result = []
    for weight in weights:
        bounds = list(box)
        bounds[axis : axis + 2] = round(start), round(start + weight * unit)
        result.append(tuple(bounds))
        start += weight * unit + gap
    return result


def size(tree, horizontal):
    if isinstance(tree, str):
        if horizontal and tree in ('亻', '刂', '阝', '忄', '扌', '氵', '讠', '彳', '月', '纟'):
            return 0.57
        if not horizontal and tree in ('艹', '宀', '冖', '亠', '灬', '心', '穴', '八', '丷'):
            return 0.45
        return 1
    op, children = tree
    values = [size(t, horizontal) for t in children]
    return sum(values) if op in ('⿰⿲' if horizontal else '⿱⿳') else max(values)


def inset(box, margins):
    left, right, top, bottom = box
    a, b, c, d = margins
    return (
        round(left + a * (right - left)),
        round(right - b * (right - left)),
        round(top + c * (bottom - top)),
        round(bottom - d * (bottom - top)),
    )


# Margins from the four sides of the outer frame. Never use a generic
# rectangular cutout for overlays, reflections or rotations.
MARGINS = {
    '⿴': (0.21, 0.21, 0.20, 0.20),
    '⿵': (0.20, 0.20, 0.26, 0.08),
    '⿶': (0.21, 0.21, 0, 0.22),
    '⿷': (0.20, 0.04, 0.20, 0.21),
    '⿸': (0.28, 0, 0.26, 0),
    '⿹': (0, 0.32, 0.33, 0),
    '⿺': (0.32, 0, 0, 0.26),
}


class Engine:
    def __init__(self, corpus, trees, traditional=()):
        self.traditional = traditional
        self.bounds = lru_cache(maxsize=16384)(self.bounds)
        self.typical = lru_cache(maxsize=8192)(self.typical)
        self.outline_box = lru_cache(maxsize=32768)(self.outline_box)
        self.corpus, self.trees = corpus, trees
        self.slots = defaultdict(list)
        self.normal = defaultdict(list)
        for ch, record in sorted(corpus.items()):
            tree = trees.get(ch)
            if not tree or isinstance(tree, str):
                continue
            op, labels = tree
            mapping = record['strokeComponents']
            if None in mapping or normalized(labels) != normalized(record['components']):
                continue
            for i, label in enumerate(labels):
                ids = tuple(j for j, k in enumerate(mapping) if k == i)
                if ids:
                    if labels == record['components']:
                        self.slots[label, op, i].append(Part(label, ch, ids))
                    key = ALIASES.get(label, label)
                    self.normal[key, op, i].append(Part(label, ch, ids))

    def bounds(self, part):
        points = [point for i in part.indices for point in self.corpus[part.donor]['medians'][i]]
        xs, ys = zip(*points)
        return min(xs), max(xs), 900 - max(ys), 900 - min(ys)

    def choose(self, label, op, slot, target, version):
        if version < 2:
            return self.standalone(label, target)
        key = ALIASES.get(label, label) if version >= 3 else label
        table = self.normal if version >= 3 else self.slots
        samples = table.get((key, op, slot), ())
        # Cache common prototypes. Never allow the target in a prototype's statistics.
        exclude = target if target == key or any(p.donor == target for p in samples) else ''
        return self.typical(key, op, slot, exclude, version, target in self.traditional)

    def standalone(self, label, target):
        if label in self.corpus and label != target:
            return Part(label, label, tuple(range(len(self.corpus[label]['medians']))))

    def typical(self, label, op, slot, exclude, version, traditional):
        table = self.normal if version >= 3 else self.slots
        samples = [p for p in table.get((label, op, slot), ()) if p.donor != exclude]
        single = self.standalone(label, exclude)
        if version >= 3:
            local = [p for p in samples if (p.donor in self.traditional) == traditional]
            if len(local) >= 3:
                samples = local
        if not samples or (len(samples) < (2 if version >= 3 else 3) and single):
            return single
        count = Counter(len(p.indices) for p in samples).most_common(1)[0][0]
        samples = [p for p in samples if len(p.indices) == count]
        center = tuple(map(median, zip(*(self.bounds(p) for p in samples))))
        return min(samples, key=lambda p: sum(abs(a - b) for a, b in zip(center, self.bounds(p))))

    def outline_box(self, part):
        xs, ys = [], []
        for i in part.indices:
            coords = list(
                map(
                    float,
                    re.findall(r'[-+]?(?:[0-9]*[.])?[0-9]+', self.corpus[part.donor]['strokes'][i]),
                )
            )
            xs.extend(coords[::2])
            ys.extend(coords[1::2])
        return min(xs), max(xs), 900 - max(ys), 900 - min(ys)

    def position(self, children, op, target, version, boxes):
        # Keep positional variants at their native aspect and height; infer the
        # remaining space from the seam if only one side has a positional sample.
        axis = 0 if op == '⿰' else 2
        known = []
        for i, t in enumerate(children):
            part = self.choose(t, op, i, target, version) if isinstance(t, str) else None
            if part and part.donor != part.label:
                native = self.outline_box(part)
                boxes[i] = tuple(round(max(0, min(1024, v))) for v in native)
                known.append(i)
        if len(known) == 1:
            i = known[0]
            j = 1 - i
            remaining = list(boxes[j])
            edge = boxes[i][axis + j]
            remaining[axis + i] = max(150, min(874, edge))
            boxes[j] = tuple(remaining)
        if version < 4:
            return
        for i in set(range(2)) - set(known):
            label = children[i]
            if not isinstance(label, str):
                continue
            original = self.standalone(ALIASES.get(label, label), target)
            if not original:
                continue
            native = self.outline_box(original)
            a = 2 - axis
            rect = list(boxes[i])
            rect[a : a + 2] = [round(max(20, min(1004, v))) for v in native[a : a + 2]]
            boxes[i] = tuple(rect)
        # Leave a small gap at a shared seam to reduce ink collisions.
        left, right = map(list, boxes)
        if version >= 5 and children[0] == children[1] and abs(left[axis + 1] - 512) > 132:
            # One-sided prototypes can crush repeated components (e.g. 囍).
            left[axis + 1], right[axis] = 484, 500
        elif left[axis + 1] + 8 > right[axis]:
            seam = (left[axis + 1] + right[axis]) // 2
            left[axis + 1], right[axis] = seam - 4, seam + 4
        boxes[:] = [tuple(left), tuple(right)]

    def frame(self, children, op, target, version, boxes):
        # A frame and its cavity are coupled. Borrow the two rectangles from
        # one exemplar instead of centering a smaller copy inside the frame.
        outer = children[0]
        if not isinstance(outer, str):
            return
        part = self.choose(outer, op, 0, target, version)
        if not part or part.donor == part.label:
            return
        remaining = tuple(
            i for i, k in enumerate(self.corpus[part.donor]['strokeComponents']) if k == 1
        )
        if remaining:
            for i, member in enumerate((part, Part('', part.donor, remaining))):
                boxes[i] = tuple(round(max(0, min(1024, v))) for v in self.outline_box(member))

    def predict(self, target, version=5):
        parts = []

        def visit(node, box, seen, parent='', slot=0):
            if isinstance(node, str):
                if node in seen or len(seen) > 8:
                    raise Unsupported('cycle/depth')
                if parent:
                    part = self.choose(node, parent, slot, target, version)
                    if part:
                        if part.donor == target:
                            raise AssertionError('target leaked into donors')
                        if min(box[1] - box[0], box[3] - box[2]) < 45:
                            raise Unsupported('too small')
                        i = len(parts)
                        parts.append((part, box))
                        return [(i, j) for j in range(len(part.indices))]
                tree = self.trees.get(node)
                if not tree or isinstance(tree, str):
                    raise Unsupported('no decomposition' if not parent else 'missing part ' + node)
                return visit(tree, box, seen | {node})
            op, children = node
            if op in LINEAR:
                weights = [size(t, op in '⿰⿲') for t in children]
                boxes = split(box, op, weights)
                if version >= 3 and box == FULL and op in '⿰⿱':
                    self.position(children, op, target, version, boxes)
            elif op in ENCLOSURES:
                boxes = [box, inset(box, MARGINS[op])]
                if version >= 4 and box == FULL:
                    self.frame(children, op, target, version, boxes)
                    if version >= 5 and children[0] == '辶' and size(children[1], True) > 3:
                        # Thin the walking radical around very dense interiors.
                        boxes = [(40, 984, 212, 980), (340, 975, 35, 723)]
            else:
                raise Unsupported('unsupported ' + op)
            groups = [visit(t, b, seen, op, i) for i, (t, b) in enumerate(zip(children, boxes))]
            return schedule(op, children[0], groups, version)

        order = visit(target, FULL, set())
        return Plan(parts, order)

    def lines(self, plan):
        """Apply the renderer’s SVG control-point transform without re-encoding paths."""
        fitted = []
        for part, (left, right, top, bottom) in plan.parts:
            x0, x1, y0, y1 = self.outline_box(part)
            sx, sy = (right - left) / (x1 - x0), (bottom - top) / (y1 - y0)
            fitted.append(
                [
                    [
                        [
                            round(x * sx + (left - x0 * sx)),
                            round(y * sy + (900 - bottom - (900 - y1) * sy)),
                        ]
                        for x, y in self.corpus[part.donor]['medians'][i]
                    ]
                    for i in part.indices
                ]
            )
        return [fitted[i][j] for i, j in plan.order]

    def render(self, plan, transform, codec):
        paths, lines = [], []
        for part, box in plan.parts:
            selection = ','.join(str(i + 1) for i in part.indices)
            p, m = transform(codec, self.corpus[part.donor], selection, ','.join(map(str, box)))
            paths.append(p)
            lines.append(m)
        return {
            'strokes': [paths[i][j] for i, j in plan.order],
            'medians': [lines[i][j] for i, j in plan.order],
            'strokeComponents': [i for i, j in plan.order],
            'components': [p.label for p, b in plan.parts],
        }
