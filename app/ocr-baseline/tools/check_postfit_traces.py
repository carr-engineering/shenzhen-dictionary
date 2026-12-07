"""Check straight-line within-scale suppression against native output captures.

The sort hook records complete candidates and native area-sort order. Captures
from different runs are matched as multisets per image because scale jobs run
concurrently. This checks filtering, independently of TextFlow and box fitting.
"""
import argparse
from collections import Counter, defaultdict
import json
import math
from pathlib import Path

import numpy as np
from shapely.geometry import Polygon


def suppress(items, order):
    assert sorted(order) == list(range(len(items)))
    assert not any(item['curved'] for item in items)
    polygons = []
    for item in items:
        x, y, w, h, degrees = item['box']
        c, s = math.cos(math.radians(degrees)), math.sin(math.radians(degrees))
        polygons.append(Polygon([(x, y), (x+c*w, y+s*w),
                                 (x+c*w-s*h, y+s*w+c*h), (x-s*h, y+c*h)]))
    removed = set()
    for i in reversed(order):
        if i in removed:
            continue
        area = items[i]['box'][2] * items[i]['box'][3]
        coverage = np.float32(0)
        for j in order:
            if i == j or j in removed or area <= 0:
                continue
            coverage += np.float32(np.float32(polygons[i].intersection(polygons[j]).area) / np.float32(area))
            if coverage > np.float32(.65):
                removed.add(i)
                break
    return [i for i in (order if removed else range(len(items))) if i not in removed]


def key(items):
    return json.dumps(items, sort_keys=True, separators=(',', ':'))


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('traces', type=Path)
    ap.add_argument('grouping', type=Path)
    ap.add_argument('--out', type=Path, required=True)
    args = ap.parse_args()
    expected = defaultdict(Counter)
    for path in args.grouping.glob('group-*.json'):
        raw = json.loads(path.read_text())
        output = json.loads(path.with_name(path.name.replace('group-', 'kept-')).read_text())
        expected[raw['tag']][key(output['items'])] += 1
    actual = defaultdict(Counter)
    stable = defaultdict(Counter)
    rows = []
    for path in sorted(args.traces.glob('postfit-*.json')):
        if path.name.startswith('postfit-out-'):
            continue
        raw = json.loads(path.read_text())
        order = json.loads(path.with_name(path.name.replace('postfit-', 'postfit-out-')).read_text())['order']
        kept = suppress(raw['items'], order)
        actual[raw['tag']][key([raw['items'][i] for i in kept])] += 1
        stable_order = sorted(range(len(raw['items'])), key=lambda i: -raw['items'][i]['box'][2]*raw['items'][i]['box'][3])
        stable_kept = suppress(raw['items'], stable_order)
        stable[raw['tag']][key([raw['items'][i] for i in stable_kept])] += 1
        rows.append(dict(file=raw['tag'], index=raw['index'], inputs=len(raw['items']),
                         kept=kept, native_order=order, stable_order=stable_order,
                         stable_same=kept == stable_kept))
    mismatches = [tag for tag in set(expected) | set(actual) if expected[tag] != actual[tag]]
    report = dict(captures=len(rows), images=len(actual), inputs=sum(r['inputs'] for r in rows),
                  outputs=sum(len(r['kept']) for r in rows), all_match=not mismatches,
                  mismatching_images=mismatches,
                  stable_sort_different_captures=sum(not r['stable_same'] for r in rows),
                  stable_sort_all_match=all(stable[tag] == expected[tag] for tag in set(expected) | set(stable)),
                  scope='Within-scale straight-line post-fit suppression; native sort order supplied.', cases=rows)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, indent=2)+'\n')
    print(json.dumps({k: v for k, v in report.items() if k != 'cases'}, indent=2))
    if mismatches:
        raise SystemExit(1)


if __name__ == '__main__':
    main()
