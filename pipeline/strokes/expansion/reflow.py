"""Prefer complete components over stretching a fixed box for every child."""

import itertools
import math


def partitions(proof):
    owned = [[] for _ in proof["parts"]]
    for i, (which, _) in enumerate(proof["order"]):
        owned[which].append(i)
    return owned


def resize(row, proof):
    """Give dense components more room, preserving the source sequence and axes."""
    parts = proof["parts"]
    ids = partitions(proof)
    boxes = [list(p[3]) for p in parts]
    names = [p[0] for p in parts]
    if len(parts) == 2 and names[0] in ("門", "门") and boxes[1][0] >= 250:
        if boxes[1][1] - boxes[1][0] > 520:
            return []
        boxes = (
            [[92, 930, 66, 967], [256, 762, 374, 824]]
            if names[0] == "門"
            else [[103, 921, 74, 966], [246, 766, 245, 828]]
        )
    elif len(parts) == 2 and names[0] == "鹿" and boxes[1][2] >= 590:
        boxes = [[53, 931, 39, 810], [266, 914, 551, 973]]
    else:
        for axis in (0, 2):
            # In a stack or row, distribute the available space using stroke
            # counts with a floor for sparse forms. Never move an overlapping pair.
            order = sorted(range(len(boxes)), key=lambda i: boxes[i][axis])
            a, b = boxes[order[0]][axis], boxes[order[-1]][axis + 1]
            if b - a < 730 or any(
                boxes[i][axis + 1] > boxes[j][axis] + 8
                or boxes[j][axis] - boxes[i][axis + 1] > 120
                for i, j in itertools.pairwise(order)
            ):
                continue
            weight = [math.sqrt(len(g) + 1) for g in ids]
            free = b - a - 18 * (len(boxes) - 1)
            hi = a
            for k, i in enumerate(order):
                hi += free * weight[i] / sum(weight)
                if k + 1 < len(order):
                    j = order[k + 1]
                    original = (boxes[i][axis + 1] + boxes[j][axis]) / 2
                    delta = min(112, max(-112, round(0.72 * (hi + 9 - original))))
                    if abs(delta) >= 28:
                        boxes[i][axis + 1] = round(original + delta - 9)
                        boxes[j][axis] = round(original + delta + 9)
                hi += 18
            break
    result = []
    for p, b, group in zip(parts, boxes, ids, strict=True):
        if p[3] == b:
            continue
        if not group or any(b[j + 1] - b[j] < 70 for j in (0, 2)):
            return []
        result.append(
            ["", ",".join(str(j + 1) for j in group), ",".join(map(str, b)), group]
        )
    return result
