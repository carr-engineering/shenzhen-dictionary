"""Normalize named, split GlyphWiki components into Chinese pen strokes."""

from dataclasses import replace
from math import dist

from correspondence import segment_spans
from skeleton import Segment
from trajectory import grouped


def component(name, segments):
    """Emit groups with the original indices consumed by each stroke."""
    sig = [(s.kind, s.start, s.end) for s in segments]
    n = len(sig)
    order = [(i,) for i in range(n)]
    s = list(segments)
    if (
        name in ('氵', '冫')
        and n == (4 if name == '氵' else 3)
        and sig[:-1] == [(2, 7, 8)] * (n - 1)
        and sig[-1] in ((2, 12, 7), (2, 32, 7))
    ):
        # The lower ink blot is a typographic serif on the rising stroke.
        # Preserve the rise and start it at the same x as the preceding dot.
        x, y = s[-2].points[0]
        u, v = s[-1].points[-1]
        if u <= x or v >= y:
            return
        s[-1] = Segment(2, 0, 7, ((x, 0.6 * y + 0.4 * s[-2].points[-1][1]), s[-1].points[1], (u, v)))
        return [([z], [i]) for i, z in enumerate(s[:-2])] + [([s[-1]], [n - 2, n - 1])]
    if name == '女' and n == 4:
        i = next(
            (k for k in (0, 2) if sig[k] in ((1, 0, 32), (1, 0, 0)) and sig[k + 1] == (2, 7, 8)), None
        )
        if i is None or dist(s[i].points[-1], s[i + 1].points[0]) > 10:
            return
        s[i] = replace(s[i], end=7)
        s[i + 1] = replace(s[i + 1], points=(s[i].points[-1], *s[i + 1].points[1:]))
        order = [(i, i + 1), (2,), (3,)] if i == 0 else [(2, 3), (1,), (0,)]
    elif name == '臣' and sig == [
        (1, 12, 13),
        (1, 2, 0),
        (1, 32, 32),
        (1, 2, 2),
        (1, 22, 23),
        (1, 2, 2),
        (1, 32, 32),
        (1, 2, 0),
    ]:
        order = [(1,), (2,), (3, 4), (5,), (6,), (0, 7)]
    elif name == '匕' and sig == [(1, 0, 13), (1, 2, 0), (2, 32, 7)]:
        order = [(1,), (0, 2)]
    elif name == '凶' and sig == [(2, 0, 7), (2, 7, 8), (1, 0, 13), (1, 0, 23), (1, 2, 2)]:
        order = [(0,), (1,), (2, 4), (3,)]
    elif name == '厶' and sig in (
        [(2, 0, 7), (2, 7, 8), (6, 0, 7)],
        [(2, 0, 7), (2, 0, 7), (2, 7, 8)],
    ):
        j = 1 if sig[1][-1] == 7 else 2
        a, b = s[0].points[-1], s[j].points[-1]
        if b[0] <= a[0]:
            return
        s[j] = Segment(1, 0, 0, (a, b))
        order = [(0, j), (3 - j,)]
    elif name == '糸' and sig == [
        (2, 0, 7),
        (2, 7, 8),
        (2, 0, 7),
        (2, 0, 7),
        (2, 7, 8),
        (1, 32, 0),
        (2, 0, 7),
        (2, 7, 8),
    ]:
        # Replace typeface-specific dots with the return legs of two 撇折.
        for i in (0, 2):
            a = s[i].points[-1]
            b = s[i + 1].points[-1] if i else s[2].points[1]
            if b[0] <= a[0]:
                return
            s[i + 1] = Segment(1, 0, 0, (a, b))
        s[5] = replace(s[5], end=4)
        order = [(0, 1), (2, 3), (4,), (5,), (6,), (7,)]
    else:
        return
    if any(len(g) > 1 and dist(s[g[0]].points[-1], s[g[1]].points[0]) > 1 for g in order):
        return
    return [([s[j] for j in g], list(g)) for g in order]


def normalize(shapes, key):
    seg = shapes.read(key)
    blocks = {}
    for name, i, j in segment_spans(shapes, key):
        match = component(name, seg[i:j])
        if match:
            blocks[i] = (j, match)
    if not blocks:
        return
    result = []
    at = 0
    for i in [*sorted(blocks), len(seg)]:
        if i < at:
            continue
        for g in grouped(seg[at:i]):
            result.append((g, list(range(at, at + len(g)))))
            at += len(g)
        if i < len(seg):
            at, match = blocks[i]
            result.extend((g, [i + j for j in ids]) for g, ids in match)
    groups, indices = zip(*result)
    if sorted(j for ids in indices for j in ids) != list(range(len(seg))):
        raise ValueError('incomplete segment map')
    return list(groups), list(indices)
