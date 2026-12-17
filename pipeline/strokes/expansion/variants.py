"""Documented display forms with a different count from the Unihan default."""

import numpy as np
from engine import Part, Plan

# The closure order here follows the two Chinese sequence tables.
# Commons is a different, mnemonic-based order for the traditional form.
BIANG = {
    '𰻞': ('辶穴月幺言幺長馬長刂心', '445344111251554554121125444412111534121115343511224544454'),
    '𰻝': ('辶穴月幺言幺长马长刂心', '445344111251554554551315431543511224544454'),
}


def biang(ch, plan):
    labels, code = BIANG[ch]
    if ''.join(p.label for p, _ in plan.parts) != labels:
        raise ValueError('changed biang recipe')
    boxes = [
        (25, 996, 212, 975),
        (257, 962, 23, 189),
        (268, 391, 210, 652),
        (421, 557, 193, 384),
        (575, 751, 186, 386),
        (771, 911, 193, 384),
        (411, 553, 401, 644),
        (568, 751, 396, 646),
        (770, 912, 401, 644),
        (922, 994, 206, 649),
        (329, 905, 663, 773),
    ]
    parts = [(p, b) for (p, _), b in zip(plan.parts, boxes)]
    parts[1] = (Part('穴', '窗', tuple(range(5))), boxes[1])
    order = [
        (i, j) for i in (1, 4, 3, 5, 7, 6, 8, 2, 9, 10, 0) for j in range(len(parts[i][0].indices))
    ]
    if sorted(order) != sorted(plan.order) or len(order) != len(code):
        raise ValueError('unexpected components')
    return Plan(parts, order)


def pressure(path, line, factor, codec):
    """Adjust the distance from SVG control points to the nearest median segment."""
    pts = np.array(line, dtype=float)
    a = pts[:-1]
    d = np.diff(pts, axis=0)
    lengths = np.maximum((d * d).sum(axis=1), 1)

    def fit(x):
        k = np.clip(((x - a) * d).sum(axis=1) / lengths, 0.0, 1.0)
        near = a + d * k[:, None]
        origin = near[np.argmin(((x - near) ** 2).sum(axis=1))]
        return np.rint(origin + (x - origin) * factor).astype(int)

    def command(c, coords):
        return ' '.join([c, *[str(v) for x in np.array(coords).reshape(-1, 2) for v in fit(x)]])

    return ' '.join(command(c, coords) for c, coords in codec.parse_path(path))


def balance(record, codec):
    for i, (label, path, line) in enumerate(
        zip(record['strokeComponents'], record['strokes'], record['medians'])
    ):
        factor = {0: 0.58, 1: 0.86, 2: 1.08, 4: 1.06, 7: 1.08, 9: 0.77, 10: 0.9}.get(label, 1.08)
        record['strokes'][i] = pressure(path, line, factor, codec)
    return record
