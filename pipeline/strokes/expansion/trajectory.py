"""Pen trajectories for skeleton-only cases. Kept in review until order is verified."""

import itertools
import math

import numpy as np
from quality import skeleton_line


def connected(a, b):
    # KAGE splits the horizontal and descending legs of a box corner.
    # Ignore purely decorative contacts between two distinct strokes.
    if math.dist(a.points[-1], b.points[0]) > 1.0:
        return False
    return (a.end, b.start) in {(2, 22), (2, 27), (13, 2), (13, 32)}


def grouped(segments):
    groups = []
    for seg in segments:
        if groups and connected(groups[-1][-1], seg):
            groups[-1].append(seg)
        else:
            groups.append([seg])
    return groups


def centerline(group, width):
    """Convert each KAGE Bézier into directed ink, including terminal hooks."""
    points = []
    for seg in group:
        for p in skeleton_line(seg):
            if not points or math.dist(p, points[-1]) > 0.35:
                points.append(tuple(map(float, p)))
    last = group[-1]
    x, y = points[-1]
    if last.end == 4:
        points.extend([(x - 0.35 * width, y + 0.3 * width), (x - width * 1.45, y - 0.38 * width)])
    elif last.end == 5:
        points.extend([(x + 0.33 * width, y - 0.35 * width), (x + 0.14 * width, y - 1.6 * width)])
    return points


def brush(line, radius, start, end):
    """Variable-width ribbon around the centerline with tapered tips and rounded joins."""
    samples = []
    for a, b in itertools.pairwise(line):
        n = max(1, math.ceil(math.dist(a, b) / 36))
        samples.extend((a[0] + (b[0] - a[0]) * i / n, a[1] + (b[1] - a[1]) * i / n) for i in range(n))
    samples.append(line[-1])
    pts = np.array(samples, dtype=float)
    direction = np.diff(pts, axis=0)
    lengths = np.linalg.norm(direction, axis=1)
    u = direction / lengths[:, None]
    tangents = np.vstack([u[0], u[1:] + u[:-1], u[-1]])
    normals = tangents[:, ::-1] * [-1, 1]
    normals /= np.maximum(0.01, np.linalg.norm(normals, axis=1))[:, None]
    s = np.r_[0.0, np.cumsum(lengths)] / lengths.sum()
    taper_start = 0.6 if start in (0, 7) else 0.18
    taper_end = 0.94 if end in (4, 5, 7) else 0.37
    pressure = (1 - taper_start * np.exp(-s * 11)) * (1 - taper_end * np.exp(-(1 - s) * 10))
    pressure *= 0.84 + 0.17 * np.abs(tangents[:, 1]) + 0.1 * np.sin(2 * math.pi * s)
    offset = normals * (radius * pressure)[:, None]
    edges = np.vstack([pts + offset, (pts - offset)[::-1]])

    def fmt(p):
        return f'{round(p[0])} {round(p[1])}'

    mid = (edges + np.roll(edges, -1, axis=0)) / 2
    return (
        'M '
        + fmt(mid[-1])
        + ' '
        + ' '.join(f'Q {fmt(a)} {fmt(b)}' for a, b in zip(edges, mid))
        + ' Z'
    )


def draw(segments, groups=None):
    if groups is None:
        groups = grouped(segments)
    width = min(14, 38 / (len(groups) + 3) ** 0.5)
    points = [centerline(g, width) for g in groups]
    xs, ys = zip(*(p for part in points for p in part))
    scale = min(4.98, 900 / max(max(xs) - min(xs), max(ys) - min(ys), 1))
    cx, cy = (min(xs) + max(xs)) / 2, (min(ys) + max(ys)) / 2
    paths, medians = [], []
    for group, part in zip(groups, points):
        line = []
        for x, y in part:
            pt = [round(512 + (x - cx) * scale), round(388 - (y - cy) * scale)]
            if not line or pt != line[-1]:
                line.append(pt)
        if len(line) < 2:
            raise ValueError('degenerate skeleton')
        paths.append(brush(line, width * scale / 2, group[0].start, group[-1].end))
        medians.append(line)
    return {
        'strokes': paths,
        'medians': medians,
        'components': [],
        'strokeComponents': [None] * len(groups),
    }
