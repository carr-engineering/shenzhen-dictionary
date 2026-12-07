"""Check the first overlap stage and cluster features of native TextFlow.

This is an evaluation-only reference. Inputs are from the optional textflow-clusters hook,
after the native orientation normalization. Image captures stay git-ignored.
"""
import argparse
import collections
import json
import math
from pathlib import Path

import numpy as np
from shapely.geometry import Polygon


def normalize_orientation(row):
    """Native TextFlow orientation normalization, not image resampling."""
    f = np.float32
    b = np.array(row['boxes'], dtype=np.float32)
    if not len(b):
        return dict(boxes=[], scores=row['scores'], rotated=False)

    def wrap(degrees):
        value = f(math.remainder(float(degrees), 360))
        if value < -180:
            value = f(value+f(360))
        if value >= 180:
            value = f(value-f(360))
        return value

    rotated = sum(45 < abs(wrap(a)) < 135 for a in b[:, 4]) > len(b)//2
    if rotated:
        for box in b:
            x, y, w, h, a = box
            box[0], box[1], box[4] = f(row['height']-y), x, wrap(f(a+f(90)))
            if abs(box[4]) >= 135:
                angle = f(box[4]*f(.017453292))
                c, s = f(math.cos(float(angle))), f(math.sin(float(angle)))
                # Rectangle corner shifts use inclusive pixel extents here.
                box[0] = int(f(f(f(c*f(w-1))+box[0])-f(s*f(h-1))))
                box[1] = int(f(f(f(s*f(w-1))+box[1])+f(c*f(h-1))))
                box[4] = wrap(f(box[4]+f(180)))
    return dict(boxes=b.tolist(), scores=row['scores'], rotated=rotated)


def geometry(boxes):
    b = np.array(boxes, dtype=np.float32)
    # Native rectangle geometry uses the float32 degree-to-radian constant.
    a = b[:, 4] * np.float32(0.017453292)
    c = np.cos(a, dtype=np.float32)
    s = np.sin(a, dtype=np.float32)
    x, y, w, h = b[:, :4].T
    p0 = b[:, :2]
    p1 = np.stack([c*w+x, s*w+y], axis=1)
    p3 = np.stack([x-s*h, c*h+y], axis=1)
    p2 = np.stack([p1[:, 0]-s*h, p1[:, 1]+c*h], axis=1)
    corners = np.stack([p0, p1, p2, p3], axis=1)
    # Keep native accumulation order rather than averaging in double precision.
    centers = ((p3*np.float32(.25) + p0*np.float32(.25)) +
               p1*np.float32(.25)) + p2*np.float32(.25)
    ends = np.stack([(p0.astype(np.float64)*.5+p3.astype(np.float64)*.5).astype(np.float32),
                     (p1.astype(np.float64)*.5+p2.astype(np.float64)*.5).astype(np.float32)], axis=1)
    reverse = ends[:, 0, 0] >= ends[:, 1, 0]
    ends[reverse] = ends[reverse, ::-1]
    return b, corners, centers, ends


def overlap_components(boxes, strict_vertical=.5, height_ratio=1.75, overlap=.3):
    b, corners, centers, _ = geometry(boxes)
    n = len(b)
    parent = list(range(n))
    low, high = corners.min(axis=1), corners.max(axis=1)
    polys = [Polygon(p) for p in corners]
    # The native spatial grid uses twice the average proposal width/height.
    cell_size = b[:, 2:4].sum(axis=0, dtype=np.float32)/np.float32(n)*2
    cells = np.trunc(centers/cell_size).astype(int)
    low_cells, high_cells = np.trunc(low/cell_size).astype(int), np.trunc(high/cell_size).astype(int)

    def root(i):
        while parent[i] != i:
            i = parent[i]
        return i

    for i in range(n):
        for j in range(i+1, n):
            # Native candidates are sorted by center x. Query the current/right
            # cell and vertical neighboring cells only when the earlier box
            # crosses their boundary; this is narrower than a fixed 3x3 query.
            a, z = (i, j) if (centers[i, 0], i) < (centers[j, 0], j) else (j, i)
            cx, cy = cells[a]
            if not (cx <= cells[z, 0] <= cx+int(high_cells[a, 0] != cx) and
                    cy-int(low_cells[a, 1] != cy) <= cells[z, 1] <= cy+int(high_cells[a, 1] != cy)):
                continue
            if np.any(np.maximum(low[i], low[j]) > np.minimum(high[i], high[j])):
                continue
            dy = abs(centers[i, 1]-centers[j, 1])
            if dy/b[i, 3] > strict_vertical or dy/b[j, 3] > strict_vertical:
                continue
            if max(b[i, 3]/b[j, 3], b[j, 3]/b[i, 3]) > height_ratio:
                continue
            if (abs(b[i, 4]-b[j, 4]) < 2 or
                    (abs(b[i, 4]) < 3 and abs(b[j, 4]) < 3 and
                     max(b[i, 2:4]) < 100 and max(b[j, 2:4]) < 100)):
                # Both native fast paths ignore rotation: the outer one for
                # small nearly upright boxes, and the overlap helper whenever
                # the two angles differ by less than two degrees.
                edge = np.maximum(0, np.minimum(b[i, :2]+b[i, 2:4], b[j, :2]+b[j, 2:4])-
                                  np.maximum(b[i, :2], b[j, :2]))
                area = np.float32(edge[0]*edge[1])
            else:
                area = np.float32(polys[i].intersection(polys[j]).area)
            if max(area/(b[i, 2]*b[i, 3]), area/(b[j, 2]*b[j, 3])) <= overlap:
                continue
            ri, rj = root(i), root(j)
            parent[max(ri, rj)] = min(ri, rj)
    groups = collections.defaultdict(list)
    for i in range(n):
        groups[root(i)].append(i)
    return list(groups.values())


def cluster_features(boxes, scores, members, rotated):
    b, _, _, ends = geometry(boxes)
    left = right = members[0]
    h = np.float32(b[left, 3])
    # The cluster average angle uses sincosf with double pi conversion.
    angles = np.array([np.float32(float(b[i, 4])*math.pi/180) for i in members])
    cos = np.array([np.float32(math.cos(float(a))) for a in angles])
    sin = np.array([np.float32(math.sin(float(a))) for a in angles])
    sc, ss = cos[0], sin[0]
    for k, i in enumerate(members[1:], 1):
        if ends[i, 0, 0] < ends[left, 0, 0]:
            left = i
        if ends[i, 1, 0] > ends[right, 1, 0]:
            right = i
        h = np.float32(h+b[i, 3])
        sc = np.float32(sc+cos[k])
        ss = np.float32(ss+sin[k])
    angle = np.float32(float(np.float32(np.float32(math.atan2(float(ss), float(sc)))*np.float32(180)))/math.pi)
    return dict(members=members, endpoints=[*ends[left, 0].tolist(), *ends[right, 1].tolist()],
                extreme_ids=[left, right, right if rotated else left],
                height=float(np.float32(h/np.float32(len(members)))), angle=float(angle),
                max_score=max(scores[i] for i in members), min_score=min(scores[i] for i in members))


def solve_graph(row):
    """Replay the native repeated shortest paths using captured graph costs.

    This validates the path solver separately from the pair-feature/cost builder.
    Native entry/exit costs remain fixed as selected nodes are removed.
    """
    n = len(row['unary'])
    pairs = row['pairs']
    active = [row['entry'][i] != 0 or row['exit'][i] != 0 for i in range(n)]
    paths = [[i] for i in range(n) if not active[i]]
    while any(active):
        parent = list(range(n))

        def root(i):
            while parent[i] != i:
                i = parent[i]
            return i

        for i, edges in enumerate(pairs):
            if not active[i]:
                continue
            for j, _ in edges:
                if active[j]:
                    ri, rj = root(i), root(j)
                    parent[max(ri, rj)] = min(ri, rj)
        components = collections.defaultdict(list)
        for i in range(n):
            if active[i]:
                components[root(i)].append(i)
        for component in components.values():
            local = {v: k for k, v in enumerate(component)}
            m = len(component)
            adj = [[] for _ in range(m+2)]
            for k, i in enumerate(component):
                for j, cost in pairs[i]:
                    if j in local:
                        adj[k].append((local[j], np.float32(np.float32(cost)+np.float32(row['unary'][j]))))
                adj[k].append((m+1, np.float32(row['exit'][i])))
                adj[m].append((k, np.float32(np.float32(row['entry'][i])+np.float32(row['unary'][i]))))
            distances = np.full(m+2, np.finfo(np.float32).max, dtype=np.float32)
            predecessor = [-1]*(m+2)
            distances[m] = 0
            for _ in range(m+1):
                changed = False
                for i, edges in enumerate(adj):
                    for j, cost in edges:
                        d = np.float32(distances[i]+cost)
                        if d < distances[j]:
                            distances[j] = d
                            predecessor[j] = i
                            changed = True
                if not changed:
                    break
            path = []
            v = predecessor[m+1]
            while v != -1 and v != m:
                assert len(path) <= m, 'Negative cycle in captured graph'
                path.append(component[v])
                v = predecessor[v]
            path.reverse()
            assert path, component
            paths.append(path)
            for i in path:
                active[i] = False
    return [[p for i in path for p in row['clusters'][row['order'][i]]] for path in paths]


def box_alignment(a, b):
    f = np.float32
    sb, cb = f(math.sin(float(f(b[4]*f(.017453292))))), f(math.cos(float(f(b[4]*f(.017453292)))))
    sa, ca = f(math.sin(float(f(a[4]*f(-.017453292))))), f(math.cos(float(f(a[4]*f(-.017453292)))))
    dx, dy = f(b[0]-a[0]), f(b[1]-a[1])
    dx2, dy2 = f(f(b[0]-f(sb*b[3]))-a[0]), f(f(f(cb*b[3])+b[1])-a[1])
    y0, y1 = f(f(dx*sa)+f(dy*ca)), f(f(dx2*sa)+f(dy2*ca))
    x0, x1 = f(f(dx*ca)-f(dy*sa)), f(f(dx2*ca)-f(dy2*sa))
    return f(max(0, min(a[3], max(y0, y1))-max(0, min(y0, y1)))), f(min(x0, x1)-a[2]), f(abs(a[3]-max(y0, y1)))


def fast_atan2(y, x):
    f = np.float32
    ax, ay = f(abs(x)), f(abs(y))
    lo, hi = min(ax, ay), max(ax, ay)
    r = f(lo/f(hi+f(1.1920929e-7)))
    rr = f(r*r)
    v = f(r*f(f(rr*f(f(rr*f(f(rr*f(-.044326555))+f(.15557866)))+f(-.3258084)))+f(.99978787)))
    if ax < ay:
        v = f(math.pi/2-float(v))
    if x < 0:
        v = f(math.pi-float(v))
    return -v if y < 0 else v


def build_graph(case, groups):
    f = np.float32
    b, _, centers, ends = geometry(case['boxes'])
    features = [cluster_features(case['boxes'], case['scores'], g, case['rotated']) for g in groups]
    # Native std::sort orders pairs by the left endpoint x, then cluster index.
    order = sorted(range(len(groups)), key=lambda i: (features[i]['endpoints'][0], i))
    features = [features[i] for i in order]
    n = len(order)
    cell_size = b[:, 2:4].sum(axis=0, dtype=np.float32)/f(len(b))*2
    cells = np.trunc(centers/cell_size).astype(int)
    pairs = [[] for _ in range(n)]
    entry, exit = np.zeros(n, np.float32), np.zeros(n, np.float32)
    unary = [-r['max_score'] for r in features]
    for i, a in enumerate(features):
        ia = a['extreme_ids'][1]
        cx, cy = cells[ia]
        for j in range(i+1, n):
            z = features[j]
            iz = z['extreme_ids'][0]
            if not (cx <= cells[iz, 0] <= cx+1 and abs(cy-cells[iz, 1]) <= 1):
                continue
            ha, hz = f(a['height']), f(z['height'])
            hmax = max(ha, hz)
            ratio = max(f(ha/hz), f(hz/ha))
            diff = abs(f(f(a['angle'])-f(z['angle'])))
            vo, hd, baseline = box_alignment(b[ia], b[iz])
            vo, hd = f(vo/hmax), f(hd/hmax)
            if vo == 0:
                continue
            direct = diff < 3 and hd < f(.2) and ((vo > f(.55) and hd > -.1) or baseline < 2)
            cost = f(0)
            if not direct:
                if ratio > f(1.75) and not (n >= 20 and diff < 3 and vo >= f(.55) and ratio <= f(2.75)):
                    continue
                distances = [f(f(dx*dx)+f(dy*dy))
                             for ea in ends[ia] for ez in ends[iz]
                             for dx, dy in [(f(ea[0]-ez[0]), f(ea[1]-ez[1]))]]
                norm = f(f(math.sqrt(float(min(distances))))/f(f(int(ha)+int(hz))/f(2)))
                if norm > f(1.5):
                    continue
                angle = f(float(f(fast_atan2(f(centers[iz, 1]-centers[ia, 1]), f(centers[iz, 0]-centers[ia, 0]))*f(180)))/math.pi)
                diffs = [min(abs(f(angle-b[k, 4])), abs(f(angle-b[k, 4]+f(180))),
                             abs(f(angle-b[k, 4]-f(180)))) for k in (ia, iz)]
                dangle = max(diffs)
                if f(22) < dangle < f(158) and norm > 0:
                    continue
                variance = 2. if norm <= f(.35) else 1. if norm < 1 else .5
                angular = (float(dangle)*math.pi)/180
                cost = f((1-math.exp(-(1-math.cos(angular))/variance))*60+float(f(norm*f(.1))))
            pairs[i].append([j, float(cost)])
            exit[i] = max(exit[i], z['max_score'])
            entry[j] = max(entry[j], z['max_score'])
    return dict(order=order, clusters=groups, unary=unary,
                entry=entry.tolist(), exit=exit.tolist(), pairs=pairs)


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('traces', type=Path)
    ap.add_argument('--out', type=Path, required=True)
    ap.add_argument('--graphs', type=Path, help='Optional textflow-components graph captures')
    ap.add_argument('--whole', type=Path, help='Optional textflow complete output captures')
    args = ap.parse_args()
    cases = collections.defaultdict(list)
    max_error = 0.
    feature_rows = []
    for path in sorted(args.traces.glob('textflow-*.json')):
        if path.name.startswith('textflow-out-'):
            continue
        row = json.loads(path.read_text())
        native = json.loads(path.with_name(path.name.replace('textflow-', 'textflow-out-')).read_text())
        actual = cluster_features(row['boxes'], row['scores'], row['members'], row['rotated'])
        errors = {k: float(np.max(np.abs(np.array(actual[k])-np.array(native[k]))))
                  for k in actual if k != 'members'}
        assert actual['members'] == native['members'], path
        assert actual['extreme_ids'] == native['extreme_ids'], (path, actual, native)
        error = max(errors.values())
        assert error < 1e-4, (path, errors)
        max_error = max(error, max_error)
        feature_rows.append(dict(index=row['index'], file=row['tag'], max_error=error, errors=errors))
        cases[(row['tag'], json.dumps(row['boxes']))].append(row)
    rows = []
    for (tag, _), group in cases.items():
        row = group[0]
        actual = overlap_components(row['boxes'])
        expected = sorted(sorted(r['members']) for r in group)
        actual = sorted(sorted(g) for g in actual)
        rows.append(dict(file=tag, proposals=len(row['boxes']), native_groups=len(expected),
                         reference_groups=len(actual), matched=actual == expected,
                         missing=[g for g in expected if g not in actual],
                         extra=[g for g in actual if g not in expected]))
    report = dict(captures=len(rows), proposals=sum(r['proposals'] for r in rows),
                  initial_clusters=len(feature_rows), max_feature_error=max_error,
                  all_overlap_groups_match=all(r['matched'] for r in rows),
                  scope='Native first overlap stage and initial cluster features. Optional captured-graph solver validation is reported separately.',
                  cases=rows, features=feature_rows)
    if args.graphs or args.whole:
        if not args.graphs or not args.whole:
            ap.error('--graphs and --whole must be supplied together')
        whole = []
        for path in args.whole.glob('textflow-*.json'):
            if path.name.startswith('textflow-out-'):
                continue
            r = json.loads(path.read_text())
            out = json.loads(path.with_name(path.name.replace('textflow-', 'textflow-out-')).read_text())
            whole.append((r, out))
        graph_rows = []
        seen = set()
        for path in sorted(args.graphs.glob('textflow-*.json')):
            if path.name.startswith('textflow-out-'):
                continue
            r = json.loads(path.read_text())
            if 'unary' not in r:
                continue
            key = (r['tag'], json.dumps(r['clusters']))
            if key in seen:
                continue
            seen.add(key)
            actual = solve_graph(r)
            # Compare group membership independent of emission order and the
            # harmless ordering of members within a native graph path.
            canonical = lambda groups: sorted(sorted(g) for g in groups)
            size = sum(map(len, r['clusters']))
            choices = [(w, o) for w, o in whole if w['tag'] == r['tag'] and w['count'] == size]
            matches = [(w, o) for w, o in choices if canonical(o['groups']) == canonical(actual)]
            case_choices = [g for (tag, _), g in cases.items() if tag == r['tag'] and
                            sorted(sorted(x['members']) for x in g) == canonical(r['clusters'])]
            assert len(case_choices) == 1, (r['tag'], size)
            computed = build_graph(case_choices[0][0], r['clusters'])
            expected_edges = {(i, j): cost for i, es in enumerate(r['pairs']) for j, cost in es}
            computed_edges = {(i, j): cost for i, es in enumerate(computed['pairs']) for j, cost in es}
            missing = [list(k) for k in expected_edges.keys()-computed_edges.keys()]
            extra = [list(k) for k in computed_edges.keys()-expected_edges.keys()]
            cost_error = max((abs(expected_edges[k]-computed_edges[k]) for k in expected_edges.keys() & computed_edges.keys()), default=0)
            built_actual = solve_graph(computed)
            built_matches = [(w, o) for w, o in choices if canonical(o['groups']) == canonical(built_actual)]
            graph_rows.append(dict(file=r['tag'], index=r['index'], proposals=size,
                                   clusters=len(r['clusters']), graph_edges=sum(map(len, r['pairs'])),
                                   reconstructed_groups=len(actual), matched=bool(matches),
                                   order_matches=computed['order'] == r['order'], missing_edges=missing,
                                   extra_edges=extra, max_pair_cost_error=cost_error,
                                   computed_graph_groups_match=bool(built_matches)))
        report['captured_graph_solver'] = dict(captures=len(graph_rows),
                all_match=all(r['matched'] for r in graph_rows),
                computed_graph_groups_all_match=all(r['computed_graph_groups_match'] for r in graph_rows),
                edge_sets_all_match=all(not r['missing_edges'] and not r['extra_edges'] for r in graph_rows),
                max_pair_cost_error=max((r['max_pair_cost_error'] for r in graph_rows), default=0),
                cases=graph_rows,
                scope='Graph construction and solver checked against captures; box fitting is not covered.')
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, indent=2)+'\n')
    print(json.dumps({k: v for k, v in report.items() if k not in ('cases', 'features')}, indent=2))


if __name__ == '__main__':
    main()
