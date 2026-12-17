"""Check exact agreement on the stroke membership of named nested parts."""

import re
from collections import Counter

from crosscheck import merge


def segment_spans(shapes, key):
    """Traverse components in lockstep with Shapes.read, preserving instance boundaries."""
    spans = []

    def visit(name, offset, depth):
        if depth > 20:
            raise ValueError('recursive component')
        start = offset
        for word in shapes.data[name].split('$'):
            fields = word.split(':')
            kind = int(fields[0]) % 100
            if kind == 99:
                offset = visit(fields[7], offset, depth + 1)
            elif kind:
                offset += 1
        match = re.fullmatch(r'u([0-9a-f]{4,6})(?:-[a-z0-9-]+)?(?:@[0-9]+)?', name)
        if match and int(match[1], 16) <= 0x10FFFF:
            spans.append((chr(int(match[1], 16)), start, offset))
        return offset

    n = visit(key, 0, 0)
    if n != len(shapes.read(key)):
        raise ValueError('segment span mismatch')
    return spans


def named_parts(comparator, ch):
    """Collect corresponding indices from the comparison model's writing schedule."""

    def visit(c, path):
        node = comparator.model(c, 'G')
        label = (path, c)
        if node['type'] == 'identity':
            strokes = visit(node['source'], path + (0,))
        elif 'strokes' in node:
            strokes = [() for _ in node['strokes']]
        else:
            strokes = merge(
                [visit(child, path + (i,)) for i, child in enumerate(node['operandList'])],
                node.get('order'),
            )
        return [(label,) + tuple(s) for s in strokes]

    rows = visit(ch, ())
    parts = {}
    for i, row in enumerate(rows):
        for name in row:
            parts.setdefault(name, set()).add(i)
    return [(label, v) for (_, label), v in parts.items() if len(v) < len(rows)]


def matched_spans(comparator, ch, shapes, plan, groups):
    ref = named_parts(comparator, ch)
    use = Counter(k for k, _ in ref)
    spans = segment_spans(shapes, plan['key'])
    count = Counter(c for c, _, _ in spans)
    references = {c: v for c, v in ref if use[c] == 1}
    if 'segments' in plan:
        for c, a, b in spans:
            if c not in references or count[c] != 1:
                continue
            ids = {
                i for i, j in enumerate(plan['order']) if all(a <= s < b for s in plan['segments'][j])
            }
            if (
                ids == references[c]
                and sum(len(plan['segments'][plan['order'][i]]) for i in ids) == b - a
            ):
                yield ids
        return
    # Recover raw segment ranges even when two adjacent strokes were joined.
    sizes = [0] * len(groups)
    for j, g in zip(plan['order'], groups, strict=True):
        sizes[j] = len(g)
    offsets = {0: 0}
    pos = 0
    for i, n in enumerate(sizes, 1):
        pos += n
        offsets[pos] = i
    for c, a, b in spans:
        if c not in references or count[c] != 1 or a not in offsets or b not in offsets:
            continue
        indices = {j for j, i in enumerate(plan['order']) if offsets[a] <= i < offsets[b]}
        if references[c] == indices:
            yield indices


def separate(comparator, ch, shapes, plan, groups, unknown):
    if not unknown:
        return []
    matches = list(matched_spans(comparator, ch, shapes, plan, groups))
    return [(i, j) for i, j in unknown if not any((i in part) != (j in part) for part in matches)]
