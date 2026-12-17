"""Pressure profiles for verified pen trajectories on the animator canvas."""

import math
from itertools import pairwise

import numpy as np


def unit(v):
    return v / np.maximum(1e-6, np.linalg.norm(v, axis=1)[:, None])


def outline(line, radius, begin, end):
    # Use arc length, including closely spaced samples on either side
    # of a corner. Stabilize the join by averaging the two unit tangents.
    samples = []
    for a, b in pairwise(line):
        n = max(1, math.ceil(math.dist(a, b) / 13))
        samples.extend((a[0] + (b[0] - a[0]) * i / n, a[1] + (b[1] - a[1]) * i / n) for i in range(n))
    samples.append(line[-1])
    points = np.array(samples)
    diff = np.diff(points, axis=0)
    lengths = np.linalg.norm(diff, axis=1)
    tangents = unit(diff)
    directions = unit(np.vstack((tangents[0], tangents[:-1] + tangents[1:], tangents[-1])))
    normals = directions[:, ::-1] * [-1, 1]
    progress = np.r_[0, np.cumsum(lengths)] / lengths.sum()
    dx, dy = points[-1] - points[0]
    s = progress
    length = lengths.sum()
    width = radius * min(1, 0.62 + length / 380)
    around = 1.0 + 0.2 * np.abs(directions[:, 1])
    force = np.interp(s, [0, 0.1, 0.46, 0.78, 0.93, 1], [0.26, 0.9, 0.73, 0.82, 0.88, 0.34]) * around
    if dx > 0 and abs(dy) < dx * 0.28 and dx > length * 0.85:
        force = np.interp(
            s, [0, 0.12, 0.47, 0.76, 0.9, 0.97, 1], [0.15, 0.82, 0.62, 0.66, 1.07, 0.75, 0.18]
        )
        points[:, 1] += width * (0.28 * np.sin(2 * np.pi * s) - 0.40 * np.sin(np.pi * s))
    elif dy < 0 and abs(dx) < -dy * 0.23 and -dy > length * 0.94:
        force = np.interp(s, [0, 0.08, 0.18, 0.62, 0.91, 1], [0.48, 1.18, 0.95, 0.93, 0.87, 0.2])
        points[:, 0] += width * (0.37 * np.sin(2 * np.pi * s) - 0.18 * np.sin(np.pi * s))
    elif begin == 7 and end == 8:
        force = np.interp(s, [0, 0.4, 0.77, 1], [0.1, 0.84, 1.04, 0.48])
    elif end == 7 and dx < 0:
        force = np.interp(s, [0, 0.1, 0.48, 0.8, 1], [0.48, 1.14, 0.83, 0.53, 0.015])
    elif begin == 7 and dx > 0 and end == 0:
        force = np.interp(s, [0, 0.4, 0.8, 1], [0.04, 0.71, 1.29, 0.015])
    if end in (4, 5, 7):
        force *= 1 - 0.98 * np.exp(-(1 - s) * 17)
    if begin in (12, 22, 27, 32):
        force[0] = 0.81
    if end in (2, 13, 32):
        force[-1] = 0.92
    edges = np.vstack(
        [
            points + normals * (width * force[:, None]),
            (points - normals * (width * force[:, None]))[::-1],
        ]
    )
    mid = np.rint((edges + np.roll(edges, -1, axis=0)) / 2).astype(int)
    edges = np.rint(edges).astype(int)
    return (
        f'M {mid[-1, 0]} {mid[-1, 1]} '
        + ' '.join(f'Q {a} {b} {c} {d}' for (a, b), (c, d) in zip(edges, mid))
        + ' Z'
    )


def style(raw, groups):
    # Apply a shallow rightward rise to the medians and outlines together.
    n = len(groups)
    radius = min(37, 116 / math.sqrt(n + 3))
    paths, lines = [], []
    for line, group in zip(raw['medians'], groups, strict=True):
        pts = [[x, round(y + 0.069 * (x - 512))] for x, y in line]
        paths.append(outline(pts, radius, group[0].start, group[-1].end))
        lines.append(pts)
    return dict(raw, strokes=paths, medians=lines)
