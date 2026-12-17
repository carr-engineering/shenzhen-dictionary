"""Refit crowded layouts with a per-component ink mask and a skeleton target."""

import itertools

import cv2
import numpy as np
from fitting import intensity, mean_error
from quality import mask, polygon


def fit_ink(record, boxes, reference):
    """Optimize centerline agreement and penalize contact between different parts."""
    points = []
    polygons = []
    for i, b in enumerate(boxes):
        a = np.asarray(b[::2], float)
        v = np.asarray(b[1::2]) - a
        lines, paths = [], []
        for label, line, path in zip(
            record['strokeComponents'], record['medians'], record['strokes']
        ):
            if label != i:
                continue
            lines.append((np.array(line) * [1, -1] + [0, 900] - a) / v)
            paths.extend((poly * 4 - a) / v for poly in polygon(path))
        points.append(lines)
        polygons.append(paths)

    def layers(i, box):
        a = np.asarray(box[::2])
        v = np.asarray(box[1::2]) - a

        def place(p):
            return np.rint((a + v * p) / 8).astype(np.int32)

        ink = cv2.fillPoly(np.zeros_like(reference), [place(p) for p in polygons[i]], 1)
        return mask([place(p) for p in points[i]]), ink

    current = list(map(tuple, boxes))
    strokes, coverage = map(list, zip(*(layers(i, b) for i, b in enumerate(boxes))))
    distances = intensity(reference)
    central = reference != 0
    for step in (108, 72, 48, 32, 20, 12):
        for i, original in enumerate(boxes):
            other = np.bitwise_or.reduce(strokes[:i] + strokes[i + 1 :])
            rest = np.bitwise_or.reduce(coverage[:i] + coverage[i + 1 :])
            margin = cv2.dilate(rest, np.ones((3, 3), np.uint8))

            def score(box, i=i, original=original, other=other, rest=rest, margin=margin):
                if min(box) < 12 or max(box) > 1012:
                    return np.inf
                for k in (0, 2):
                    n = box[k + 1] - box[k]
                    before = original[k + 1] - original[k]
                    if n < max(45, before * 0.46) or n > before * 1.75:
                        return np.inf
                lines, shape = layers(i, box)
                overlap = np.count_nonzero(shape & rest)
                almost = np.count_nonzero(shape & margin)
                merged = other | lines
                f = mean_error(distances[merged != 0])
                b = mean_error(intensity(merged)[central])
                move = sum((x - y) ** 2 for x, y in zip(box, original)) / 390000
                return max(f, b) + 0.4 * min(f, b) + move + 0.045 * overlap + 0.012 * almost

            for axis in (0, 2):
                opts = [current[i]]
                for lo, hi in itertools.product((-1, 0, 1), repeat=2):
                    if lo == hi == 0:
                        continue
                    b = list(current[i])
                    b[axis] += lo * step
                    b[axis + 1] += hi * step
                    opts.append(tuple(b))
                current[i] = min(opts, key=score)
            strokes[i], coverage[i] = layers(i, current[i])
    return current
