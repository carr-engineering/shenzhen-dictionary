"""Offline piecewise membership reconstruction from the cached native disassembly.

Checks surviving subset groups from earlier complete captures. Direct piecewise
input/output fixtures are still required to check deleted segments and fitted
coefficients; this script must not be treated as complete stage equivalence.
"""
import argparse
import json
import math
from pathlib import Path

import numpy as np

from check_fit_traces import centers, rectangle
from check_textflow_traces import normalize_orientation, overlap_components, cluster_features

F = np.float32


def segment_fit(boxes):
    """Piecewise solver's coefficients; normalization differs from RANSAC."""
    points = centers(boxes)
    sx = sy = xx = yy = xy = 0.
    for x, y in points:
        sx += float(x)
        sy += float(y)
        xx += float(F(x*x))
        yy += float(F(y*y))
        xy += float(F(x*y))
    count = len(boxes)
    xx -= sx*sx/count
    yy -= sy*sy/count
    xy = -(xy-sx*sy/count)
    p, q = (xy, xx) if abs(yy) <= abs(xx) else (yy, xy)
    angle = F(math.atan2(-p, q)*180/math.pi) if abs(q) >= .0001 else F(90)
    if angle > 90:
        angle = F(angle-F(180))
    if angle < -90:
        angle = F(angle+F(180))
    inv = F(F(1)/F(math.sqrt(p*p+q*q)))
    nx, ny = F(p*float(inv)), F(q*float(inv))
    distance = F(sx*float(nx)/count+sy*float(ny)/count)
    if distance < -.0001:
        nx, ny, distance = -nx, -ny, -distance
    return dict(angle=float(angle), line=[float(nx), float(ny), float(distance)])


def piecewise(boxes, members, anchors, maximum=3):
    """Return native-style groups, including its singleton endpoint behavior."""
    n = len(boxes)
    if n < 2:
        return [members[:]]
    points = centers(boxes)
    vertical = sum(45 < abs(math.remainder(float(b[5]), 360)) < 135 for b in boxes) > n//2
    if vertical:
        points = points[:, ::-1]
    order = sorted(range(n), key=lambda i: (float(points[i, 0]), members[i], i))
    ids = [members[i] for i in order]
    prefix = np.zeros((n+1, 5), dtype=np.float64)
    for k, i in enumerate(order):
        x, y = points[i]
        prefix[k+1] = prefix[k] + [float(x), float(y), float(F(x*x)), float(F(y*y)), float(F(x*y))]

    def cost(start, end):
        count = end-start+1
        if count <= 2:
            return F(0)
        sx, sy, sxx, syy, sxy = prefix[end+1]-prefix[start]
        cov = sxy-sx*sy/count
        return F(abs((syy-sy*sy/count)-cov*cov/(sxx-sx*sx/count+.0001))/(count-2))

    limit = min(n//2, maximum)
    dp = np.zeros((limit, n), dtype=np.float32)
    parent = np.zeros((limit, n), dtype=np.int32)
    for end in range(3, n):
        dp[0, end] = cost(0, end)
    for row in range(1, limit):
        for end in range(row+2, n):
            best = np.finfo(np.float32).max
            chosen = -1
            for k in range(end, 1, -1):
                start = k-1
                loss = cost(start, end)
                # The native hash-set header encodes logical size as size*2.
                # Its raw header test >3 therefore means at least two anchors.
                if len(anchors) > 1 and ids[start] not in anchors:
                    loss = F(100000)
                value = F(loss+dp[row-1, k-2])
                if value < best:
                    best, chosen = value, k-2
            dp[row, end], parent[row, end] = best, chosen
    minimum = min(dp[:, n-1])
    selected = limit-1
    for row in range(limit):
        value = dp[row, n-1]
        if float(value) < float(minimum)*1.1 or float(abs(F(minimum-value))) < .01:
            selected = row
            break
    ends = [n-1]
    row = selected
    while True:
        previous = int(parent[row, ends[-1]])
        ends.append(previous)
        if previous <= 0 or row <= 0:
            break
        row -= 1
    if selected == 0:
        ends.append(0)
    result = []
    start = 0
    for end in reversed(ends[:-1]):
        result.append(ids[start:end+1])
        start = end+1
    return result


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('grouping', type=Path)
    ap.add_argument('audit', type=Path)
    ap.add_argument('--rectangle', type=Path, help='Existing rectangle input/output captures to check segment coefficients')
    ap.add_argument('--out', type=Path, required=True)
    args = ap.parse_args()
    cases = json.loads(args.audit.read_text())['cases']
    def box_key(boxes):
        return tuple(sorted(tuple(float(F(v)) for v in b) for b in boxes))
    fitted = {}
    if args.rectangle:
        for path in args.rectangle.glob('fit-*.json'):
            if path.name.startswith('fit-out-'):
                continue
            raw = json.loads(path.read_text())
            output = json.loads(path.with_name(path.name.replace('fit-', 'fit-out-')).read_text())
            fitted.setdefault((raw['tag'], box_key(raw['boxes'])), []).append((raw, output))
    rows = []
    fit_rows = []
    for case in cases:
        if not case['parents']:
            continue
        raw = json.loads((args.grouping/f'group-{case["index"]:05}.json').read_text())
        normalized = normalize_orientation(raw)
        components = overlap_components(normalized['boxes'])
        features = [cluster_features(normalized['boxes'], raw['scores'], c, normalized['rotated']) for c in components]
        for members in case['parents']:
            wanted = [g for g in case['surviving_subsets'] if set(g) < set(members)]
            anchors = {c['extreme_ids'][2] for c in features if set(c['members']).issubset(members)}
            boxes = [[i, *raw['boxes'][i]] for i in members]
            minimum = raw['config_words_offset_0x70'][(0x13c-0x70)//4]
            # The wrapper copies each proposal separately when the group is
            # too short for the piecewise solver, rather than fitting it.
            actual = [[i] for i in members] if len(members) <= minimum else piecewise(boxes, members, anchors)
            if args.rectangle and len(members) > minimum:
                for group in actual:
                    if len(group) < 2:
                        continue
                    segment_boxes = [[i, *raw['boxes'][i]] for i in group]
                    found = fitted.get((raw['tag'], box_key(segment_boxes)), [])
                    fit = segment_fit(segment_boxes)
                    matches = []
                    for fixture, output in found:
                        angle_error = abs(float(F(fixture['float_args'][0]))-fit['angle'])
                        normal_error = max(abs(float(F(a))-b) for a, b in zip(fixture['line'], fit['line']))
                        computed = rectangle({**fixture, 'line': fit['line'],
                                              'float_args': [fit['angle'], *fixture['float_args'][1:]]})
                        equal_bounds = computed['box'][:4] == output['items'][0]['box'][:4]
                        matches.append(dict(fixture=fixture['index'], angle_error=angle_error,
                                            normal_error=normal_error, equal_bounds=equal_bounds,
                                            same_member_order=group == fixture['members'],
                                            matched=angle_error < .003 and normal_error < .003 and equal_bounds))
                    fit_rows.append(dict(file=case['file'], index=case['index'], members=group,
                                         matched=any(m['matched'] for m in matches), matches=matches))
            canonical = {tuple(sorted(g)) for g in actual}
            missing = [g for g in wanted if tuple(g) not in canonical]
            rows.append(dict(file=case['file'], index=case['index'], members=members,
                             anchors=sorted(anchors), expected_survivors=wanted, computed=actual, missing=missing))
    report = dict(source_groups=len(rows), surviving_groups=sum(len(r['expected_survivors']) for r in rows),
                  mismatching_source_groups=sum(bool(r['missing']) for r in rows),
                  all_surviving_subsets_match=all(not r['missing'] for r in rows),
                  fitted_segments=len(fit_rows), fitted_segments_matched=sum(r['matched'] for r in fit_rows),
                  all_fitted_segments_match=all(r['matched'] for r in fit_rows) if args.rectangle else None,
                  scope='Source groups identified by surviving subsets. Existing rectangle captures cover their multi-proposal segments; other fallback calls and deleted singletons still need a direct oracle.',
                  cases=rows, segment_cases=fit_rows)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, indent=2)+'\n')
    print(json.dumps({k: v for k, v in report.items() if k not in ('cases', 'segment_cases')}, indent=2))


if __name__ == '__main__':
    main()
