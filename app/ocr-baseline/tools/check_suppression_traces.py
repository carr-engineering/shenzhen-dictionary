"""Validate the native straight-line cross-scale suppression on captured fixtures.

Uses Shapely for an independent geometric reference. Curved-line behavior must
be investigated separately before supporting it; the current six-photo inputs
are all straight rotated rectangles. This does not change production OCR.
"""
import argparse
import json
import math
from pathlib import Path

import numpy as np
from shapely.geometry import Polygon


def suppress(items, iou_threshold, coverage_threshold):
    if any(item['curved'] for item in items):
        raise ValueError('This reference covers straight rotated rectangles only')
    polygons = []
    for item in items:
        x, y, w, h, degrees = item['box']
        c, s = math.cos(math.radians(degrees)), math.sin(math.radians(degrees))
        polygons.append(Polygon([(x, y), (x+c*w, y+s*w),
                                 (x+c*w-s*h, y+s*w+c*h), (x-s*h, y+c*h)]))
    n = len(items)
    if not n:
        return []
    areas = np.array([polygon.area for polygon in polygons])
    overlap = np.array([[a.intersection(b).area for b in polygons] for a in polygons])
    iou = overlap / (areas[:, None]+areas[None, :]-overlap+1e-8)
    removed = np.zeros(n, bool)
    # Native order matters: later scales first, then original candidate order.
    for i in range(n-1, -1, -1):
        # The native overlap cache stores keys min_index + max_index*n, while
        # this lookup uses j + i*n. Only the earlier-index pairs are present.
        for j in range(i):
            if i == j or removed[j] or iou[i, j] <= iou_threshold:
                continue
            if items[i]['score'] <= items[j]['score']:
                removed[i] = True
            else:
                removed[j] = True
    # Several stronger boxes from earlier scales can jointly suppress a line.
    # Native code sums pairwise coverages; it does not compute their union.
    for i in range(n-1, -1, -1):
        if removed[i]:
            continue
        coverage = np.float32(0)
        for j in range(i):
            if (removed[j] or items[i]['scale'] == items[j]['scale'] or
                    items[i]['score'] > items[j]['score'] or iou[i, j] > iou_threshold):
                continue
            coverage += np.float32(overlap[i, j] / areas[i])
        if coverage > coverage_threshold:
            removed[i] = True
    return [i for i in range(n) if not removed[i]]


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('traces', type=Path)
    ap.add_argument('--out', type=Path, required=True)
    args = ap.parse_args()
    rows = []
    for path in sorted(args.traces.glob('suppress-*.json')):
        native = json.loads(path.read_text())
        expected = json.loads(path.with_name(path.name.replace('suppress-', 'kept-')).read_text())['items']
        kept = list(range(len(native['items']))) if native['disabled'] else suppress(
            native['items'], native['iou_threshold'], native['coverage_threshold'])
        actual = [{k: v for k, v in native['items'][i].items() if k != 'scale'} for i in kept]
        assert actual == expected, f'Suppression differs on {native["tag"]}'
        rows.append(dict(file=native['tag'], inputs=len(native['items']), kept=len(actual), indices=kept))
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(rows, indent=2)+'\n')
    print(json.dumps(dict(captures=len(rows), inputs=sum(r['inputs'] for r in rows),
                         kept=sum(r['kept'] for r in rows), all_matched=True), indent=2))


if __name__ == '__main__': main()
