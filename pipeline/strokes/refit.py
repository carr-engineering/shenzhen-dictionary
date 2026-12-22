"""Replay audited drawing changes with only the standard library and animator codec."""

import itertools
import json
from hashlib import sha256
from pathlib import Path

PLAN = Path(__file__).with_name("components") / "refits.json"


def digest(row):
    return sha256(
        json.dumps(
            row, sort_keys=True, ensure_ascii=False, separators=(",", ":")
        ).encode()
    ).hexdigest()


def adjust(path, line, gain, codec):
    """Scale each control point around its projection on the directed pen path."""
    segments = []
    for (x, y), (u, v) in itertools.pairwise(line):
        dx, dy = u - x, v - y
        if dx or dy:
            segments.append((x, y, dx, dy, dx * dx + dy * dy))

    if not segments:
        raise ValueError("Cannot adjust an empty pen path")

    def point(a, b):
        best = float("inf")
        for x, y, dx, dy, length2 in segments:
            t = min(1, max(0, ((a - x) * dx + (b - y) * dy) / length2))
            ux, uy = a - x - t * dx, b - y - t * dy
            d = ux * ux + uy * uy
            if d < best:
                best = d
                px, py = ux, uy
        return round(a + (gain - 1) * px), round(b + (gain - 1) * py)

    out = []
    for op, coords in codec.parse_path(path):
        out.append(op)
        for a, b in zip(coords[::2], coords[1::2]):
            out.extend(map(str, point(a, b)))
    return " ".join(out)


def place(codec, transform, corpus, orig, pieces):
    paths, lines = orig["strokes"][:], orig["medians"][:]
    taken = set()
    for donor, selection, bounds, ids in pieces:
        source = corpus[donor] if donor else orig
        new, medians = transform(codec, source, selection, bounds)
        for index, path, line in zip(ids, new, medians, strict=True):
            if index in taken or not 0 <= index < len(paths):
                raise ValueError("Repeated or invalid destination")
            taken.add(index)
            paths[index], lines[index] = path, line
    return dict(orig, strokes=paths, medians=lines)


def replay(codec, transform, corpus, orig, plan):
    if digest(orig) != plan["before"]:
        raise ValueError("Drawing changed since refit")
    row = place(codec, transform, corpus, orig, plan["pieces"])
    for i, gain in plan["pressure"]:
        row["strokes"][i] = adjust(row["strokes"][i], row["medians"][i], gain, codec)
    if digest(row) != plan["after"]:
        raise ValueError("Non-reproducible drawing change")
    return row
