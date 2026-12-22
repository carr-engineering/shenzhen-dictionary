"""Independent checks on directed medians, ink and component placement."""

from __future__ import annotations

import itertools
import math
import re
from functools import lru_cache

import cv2
import numpy as np


def classes(points):
    """Possible five-way codes. Permit a hook as a turn as well as a vertical."""
    x0, y0 = points[0]
    x1, y1 = points[-1]
    dx, dy = x1 - x0, y0 - y1
    length = sum(math.dist(a, b) for a, b in itertools.pairwise(points))
    if length < 5:
        return ''
    xs, ys = zip(*points)
    w, h = max(xs) - min(xs), max(ys) - min(ys)
    straight = math.hypot(dx, dy) / length
    # Brush entry often starts with a short movement to the right.
    # Classify the sustained direction independently of this initial flourish.
    right = max(xs)
    travel = right - x1
    lift = y1 - min(ys)
    start_overhang = right - x0
    if dx > 0 and -dy > 0.32 * dx and straight > 0.75:
        return '14' if -dy < dx * 1.8 else '1'
    if h > 1.8 * w and dy > 0.54 * h:
        if lift > 0.12 * h and dx > 0:
            return '5'
        if lift > 0.06 * h and travel > 0.10 * h:
            return '25'
        if travel > 0.12 * h and y1 <= min(ys) + 0.05 * h and dx < 0:
            return '34' if length < 260 else '32'
        if straight < 0.86 and dx > 0:
            return '5'
        if dy < 200 and (w > 0.12 * h or length < 135):
            return '24' if dx >= 0 else '234'
        return '2'
    if (
        dx < 0
        and dy > 0
        and start_overhang < min(0.36 * w, 85)
        and straight > 0.60
        and lift < 0.18 * h
    ):
        return '34' if length < 240 else '3'
    if straight < 0.81 or (dx < 0 and start_overhang > 0.42 * w):
        return '5'
    if dx > abs(dy) and straight > 0.91:
        if dy > 0.30 * dx or h > 0.21 * w:
            return '41' if dy > 0 else '14'
        return '1'
    if dx < 0 and dy >= 0:
        return '34' if length < 240 else '3'
    if dx > 0 and dy > 0:
        return '45' if straight < 0.9 else '4'
    return '5'


def best_code(medians, refs):
    predictions = [classes(p) for p in medians]
    options = []
    for variant in refs:
        if len(variant) != len(predictions):
            continue
        errors = tuple(i for i, (k, p) in enumerate(zip(variant, predictions)) if k not in p)
        options.append(
            (
                len(errors),
                sum(not p.startswith(k) for p, k in zip(predictions, variant)),
                variant,
                errors,
            )
        )
    if not options:
        return '', ()
    _, _, code, errors = min(options)
    return code, errors


def skeleton_line(seg):
    pts = np.array(seg.points, dtype=float)
    if seg.kind in (1, 3, 4):
        return pts
    t = np.linspace(0, 1, 9)[:, None]
    start = 1 if seg.kind == 7 else 0
    curve = pts[start:]
    while len(curve) > 1:
        curve = np.stack([(1 - t) * a + t * b for a, b in itertools.pairwise(curve)])
    return np.vstack([pts[:start], curve[0]])


def mask(lines, size=128):
    result = np.zeros((size, size), np.uint8)
    cv2.polylines(result, lines, False, 1, 1)
    return result


def reference_mask(segments):
    return mask([np.rint(skeleton_line(s) * 0.64).astype(np.int32) for s in segments])


def skeleton_distance(record, ref):
    """Both directed distances in a 128 by 128 raster. Measure the long tail too."""
    a = mask(
        [np.rint((np.array(p) * [1, -1] + [0, 900]) / 8).astype(np.int32) for p in record['medians']]
    )
    b = ref

    def directed(first, second):
        dist = cv2.distanceTransform(1 - second, cv2.DIST_L2, 5)[first != 0]
        if not len(dist):
            return 999.0, 999.0
        return float(dist.mean()), float(np.quantile(dist, 0.95))

    (u, x), (v, y) = directed(a, b), directed(b, a)
    return round(max(u, v), 3), round(max(x, y), 3)


@lru_cache(maxsize=16384)
def polygon(path):
    """Flatten quadratic and cubic contours, retaining subpaths for holes."""
    paths = []
    for cmd, values in re.findall('([MLQCZ])([^MLQCZ]*)', path):
        coords = list(map(float, values.split()))
        if cmd == 'Z':
            continue
        if cmd == 'M':
            paths.append([])
        if cmd in 'ML':
            paths[-1].append(tuple(coords))
            continue
        x, y = paths[-1][-1]
        for i in range(1, 7):
            t = i / 6
            u = 1 - t
            if cmd == 'Q':
                a, b, c, d = coords
                point = (u * u * x + 2 * u * t * a + t * t * c, u * u * y + 2 * u * t * b + t * t * d)
            else:
                a, b, c, d, e, f = coords
                point = (
                    u**3 * x + 3 * u * u * t * a + 3 * u * t * t * c + t**3 * e,
                    u**3 * y + 3 * u * u * t * b + 3 * u * t * t * d + t**3 * f,
                )
            paths[-1].append(point)
    return [np.rint((np.array(p) * [1, -1] + [0, 900]) / 4).astype(np.int32) for p in paths]


def ink(record):
    """Check the actual filled outline and how much of it a median sweep reveals."""
    shape = (256, 256)
    union = np.zeros(shape, np.uint8)
    owner = np.zeros(shape, np.uint8)
    flags = set()
    for label, path, line in zip(record['strokeComponents'], record['strokes'], record['medians']):
        polys = polygon(path)
        if any(p.min() < -1 or p.max() > 256 for p in polys):
            flags.add('edge')
        p = np.zeros(shape, np.uint8)
        cv2.fillPoly(p, polys, 1)
        if p.sum() < 6 or not classes(line):
            flags.add('empty')
        sweep = np.zeros(shape, np.uint8)
        points = np.rint((np.array(line) * [1, -1] + [0, 900]) / 4).astype(np.int32)
        cv2.polylines(sweep, [points], False, 1, 50)
        if (p & (1 - sweep)).sum() > 0.015 * p.sum():
            flags.add('reveal')
        if label is not None:
            if np.count_nonzero((p != 0) & (owner != 0) & (owner != label + 1)) > 4:
                flags.add('collision')
            owner[p != 0] = label + 1
        union |= p
    return sorted(flags)


def contacts(record):
    """Six units on the 1024-unit canvas allow one rounded skeleton grid step."""
    masks = {}

    def mask(i):
        if i not in masks:
            image = np.zeros((256, 256), np.uint8)
            cv2.fillPoly(image, polygon(record['strokes'][i]), 1)
            masks[i] = image
        return masks[i]

    lines = record['medians']
    for j, i in itertools.combinations(range(len(lines)), 2):
        for a, b in itertools.product((0, -1), repeat=2):
            if math.dist(lines[i][a], lines[j][b]) <= 6:
                area = cv2.countNonZero(cv2.bitwise_and(mask(i), mask(j)))
                yield ((i + 1) * (-1 if a else 1), (j + 1) * (-1 if b else 1)), area


# A single pixel where two tapered tips touch can disappear when scaled.
MIN_JOIN_PIXELS = 12


def weak_joins(record):
    return {pair: area for pair, area in contacts(record) if area < MIN_JOIN_PIXELS}


def width(path, line):
    length = sum(math.dist(a, b) for a, b in itertools.pairwise(line))
    area = sum(cv2.contourArea(p) * 16 for p in polygon(path))
    return area / max(1, length), length


def weights(row):
    # Fitted from the animator's area/arc-length medians, by pen angle and
    # character complexity. Leave ordinary pressure variation alone.
    n = len(row["strokes"])
    standard = min(55, max(39, 57.5 - 0.72 * n))
    for path, line in zip(row["strokes"], row["medians"]):
        w, l = width(path, line)
        x, y = line[0]
        dx, dy = line[-1][0] - x, line[-1][1] - y
        factor = 1
        if dx > 0.91 * l and abs(dy) < 0.36 * dx:
            factor = 0.83
        elif dx < -0.34 * l and -dy > 0.35 * l and l >= 215:
            factor = 0.91
        yield w / (standard * factor)


def severity(ratios):
    return round(max([1.0] + [max(0.92 / max(v, 0.01), v) for v in ratios]), 3)
