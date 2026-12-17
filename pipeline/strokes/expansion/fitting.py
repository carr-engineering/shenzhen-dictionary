"""Refine component boxes using the distance between the two ink skeletons."""

import cv2
import numpy as np
from quality import mask


def intensity(part):
    return cv2.distanceTransform(1 - part, cv2.DIST_L2, 5)


def mean_error(samples):
    # A long unrelated tail should cost more than a small stroke-width offset.
    return float(samples.mean() + 0.06 * (samples * samples).mean())


def fit_boxes(record, boxes, reference):
    """Try bounded translations and edge moves, keeping outlines and medians together.

    The fitting target is the independent skeleton only. Do not use any test font.
    """
    normalized = []
    for i, box in enumerate(boxes):
        origin = np.array(box[::2], float)
        scale = np.array(box[1::2]) - origin
        strokes = [
            ((np.array(line) * [1, -1] + [0, 900]) - origin) / scale
            for owner, line in zip(record['strokeComponents'], record['medians'])
            if owner == i
        ]
        normalized.append(strokes)

    def raster(i, b):
        origin = np.array(b[::2])
        scale = np.array(b[1::2]) - origin
        return mask([np.rint((pts * scale + origin) / 8).astype(np.int32) for pts in normalized[i]])

    target = reference.astype(bool)
    distances = intensity(reference)
    current = list(map(tuple, boxes))
    layers = [raster(i, box) for i, box in enumerate(boxes)]
    for step in (56, 28, 14):
        for i, original in enumerate(boxes):
            others = np.bitwise_or.reduce(layers[:i] + layers[i + 1 :])

            def evaluate(b, original=original, others=others, i=i):
                if min(b) < 14 or max(b) > 1010:
                    return np.inf
                for axis in [0, 2]:
                    size = b[axis + 1] - b[axis]
                    old = original[axis + 1] - original[axis]
                    if size < max(55, old * 0.74) or size > old * 1.32:
                        return np.inf
                draft = raster(i, b)
                if (draft & others).sum() > 3:
                    return np.inf
                merged = draft | others
                forward = mean_error(distances[merged != 0])
                backward = mean_error(intensity(merged)[target])
                penalty = sum((a - c) ** 2 for a, c in zip(b, original)) / 75000
                return max(forward, backward) + 0.35 * min(forward, backward) + penalty

            for axis in [0, 2]:
                options = [current[i]]
                for low, high in [
                    (-1, -1),
                    (1, 1),
                    (0, -1),
                    (0, 1),
                    (-1, 0),
                    (1, 0),
                    (-1, 1),
                    (1, -1),
                ]:
                    b = list(current[i])
                    b[axis] += low * step
                    b[axis + 1] += high * step
                    options.append(tuple(b))
                current[i] = min(options, key=evaluate)
            layers[i] = raster(i, current[i])
    return current
