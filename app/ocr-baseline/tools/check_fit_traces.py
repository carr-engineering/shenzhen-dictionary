"""Check native RANSAC line fitting and straight rectangle construction.

The captures come from evaluation-only hooks; this script changes no app code.
Both float32 arithmetic and the native seed/early-exit behavior matter.
"""
import argparse
import json
import math
from pathlib import Path

import numpy as np

F = np.float32
RAD = F(.017453292)


def trig(angle):
    radians = F(F(angle)*RAD)
    return F(math.cos(float(radians))), F(math.sin(float(radians)))


def centers(boxes):
    result = []
    for _, x, y, w, h, angle in boxes:
        c, s = trig(angle)
        hh, hw = F(F(h)*F(.5)), F(F(w)*F(.5))
        result.append([F(F(F(x)-F(s*hh))+F(c*hw)), F(F(F(c*hh)+F(y))+F(s*hw))])
    return np.array(result, dtype=np.float32)


def least_squares(points, indices):
    # Native accumulates float32 products into doubles, not double products.
    sx = sy = sxx = syy = sxy = 0.
    for i in indices:
        x, y = points[i]
        sx += float(x); sy += float(y)
        sxx += float(F(x*x)); syy += float(F(y*y)); sxy += float(F(x*y))
    n = len(indices)
    xx, yy, negxy = (sxx-sx*sx/n)/n, (syy-sy*sy/n)/n, -(sxy-sx*sy/n)/n
    p, q = (negxy, xx) if abs(yy) <= abs(xx) else (yy, negxy)
    if abs(q) >= .0001:
        angle = F(math.atan2(-p, q)*180/math.pi)
        intercept = F(sy/n+sx*(p/q)/n)
    else:
        angle, intercept = F(90), F(sx/n)
    inv = 1/math.sqrt(p*p+q*q)
    nx, ny = F(p*inv), F(q*inv)
    d = F(sx*float(nx)/n+sy*float(ny)/n)
    if d < 0:
        nx, ny, d = -nx, -ny, -d
    return angle, intercept, [nx, ny, d]


def ransac(row):
    boxes, members = row['boxes'], row['members']
    points = centers(boxes)
    n = len(boxes)
    heights = F(0)
    cs = sn = F(0)
    first = F(boxes[0][5])
    for _, _, _, _, h, raw in boxes:
        heights = F(heights+F(h))
        angle = F(raw)
        if abs(F(first-angle-F(180))) < abs(F(first-angle)):
            angle = F(angle+F(180))
        elif abs(F(first-angle+F(180))) < abs(F(first-angle)):
            angle = F(angle-F(180))
        c, s = trig(angle)
        cs, sn = F(cs+c), F(sn+s)
    average_height = F(heights/F(n))
    mean_angle = F(float(F(math.atan2(float(sn), float(cs))))*180/math.pi)
    if n < row['integer_args'][0]:
        sx = sy = F(0)
        for x, y in points:
            sx, sy = F(sx+x), F(sy+y)
        mx, my = F(sx/F(n)), F(sy/F(n))
        radians = (float(mean_angle)+90)*float(RAD)
        nx, ny = F(math.cos(radians)), F(math.sin(radians))
        d = F(F(sx*nx)/F(n)+F(sy*ny)/F(n))
        if d < -.0001:
            nx, ny, d = -nx, -ny, -d
        intercept = my
        if abs(math.fmod(float(mean_angle), 180)-90) > .0001:
            intercept = F(my-F(F(F(math.tan(float(F(mean_angle*RAD))))*sx)/F(n)))
        return dict(inliers=members, outliers=[], angle=float(mean_angle), intercept=float(intercept),
                    line=[float(nx), float(ny), float(d)], average_height=float(average_height))
    threshold = max(F(1.5), F(average_height*F(row['float_args'][0])))
    seed = 301

    def random_index():
        nonlocal seed
        seed = seed*16807 % 2147483647
        return seed % n

    best = []
    best_out = []
    selected = []
    early = False
    for _ in range(row['integer_args'][1]):
        a, b = random_index(), random_index()
        while b == a:
            b = random_index()
        ax, ay = points[a]
        bx, by = points[b]
        dx, dy = F(bx-ax), F(by-ay)
        denominator = float(F(math.sqrt(float(F(F(dx*dx)+F(dy*dy))))))+.0001
        inside, outside = [], []
        for i, (x, y) in enumerate(points):
            numerator = abs(F(F(F(ay*bx)+F(F(dy*x)-F(dx*y)))-F(ax*by)))
            distance = F(float(numerator)/denominator)
            (inside if distance < threshold else outside).append(i)
        ratio = F(F(len(inside))/F(n))
        if ratio >= F(row['float_args'][1]):
            selected, early = inside, True
            break
        if len(inside) > len(best):
            best, best_out = inside, outside
    if not early:
        if F(F(len(best))/F(n)) < F(row['float_args'][2]):
            return dict(inliers=[], outliers=members, average_height=float(average_height))
        selected = best
    angle, intercept, line = least_squares(points, selected)
    if abs(F(mean_angle-angle-F(180))) < abs(F(mean_angle-angle)):
        angle = F(angle+F(180))
    elif abs(F(mean_angle-angle+F(180))) < abs(F(mean_angle-angle)):
        angle = F(angle-F(180))
    return dict(inliers=members if early else [members[i] for i in selected],
                outliers=[] if early else [members[i] for i in best_out],
                angle=float(angle), intercept=float(intercept), line=[float(v) for v in line],
                average_height=float(average_height))


def rectangle(row):
    b = row['boxes']
    nx, ny, d = map(F, row['line'])
    height_sum = cs = sn = F(0)
    height_sq = 0.
    for _, _, _, _, h, a in b:
        height_sum = F(height_sum+F(h)); height_sq += h*h
        c, s = trig(a); cs, sn = F(cs+c), F(sn+s)
    n = F(len(b)); height = F(height_sum/n); half_height = F(height*F(.5))
    angle_variance = F(1-F(math.sqrt(float(F(F(cs*cs)+F(sn*sn)))))/n)
    projected = []
    top_sum = bottom_sum = top_sq = F(0)
    bottom_sq = 0.
    top_max = bottom_max = F(0)
    for _, x, y, w, h, a in b:
        x, y, w, h = map(F, (x, y, w, h)); c, s = trig(a)
        p0 = np.array([x, y], dtype=np.float32)
        p1 = np.array([F(c*w+x), F(s*w+y)], dtype=np.float32)
        p3 = np.array([F(x-s*h), F(c*h+y)], dtype=np.float32)
        p2 = np.array([F(p1[0]-s*h), F(p1[1]+c*h)], dtype=np.float32)
        left, right = F((p0+p3)*F(.5)), F((p1+p2)*F(.5))
        for px, py in (left, right):
            projected.append([F(nx*d+F(F(F(ny*px)-F(nx*py))*ny)),
                              F(ny*d+F(F(F(nx*py)-F(ny*px))*nx))])
        top, bottom = F((p0+p1)*F(.5)), F((p3+p2)*F(.5))
        dt = abs(F(F(F(nx*F(p0[0]+p1[0]))*F(.5))+F(F(ny*F(p0[1]+p1[1]))*F(.5))-d))
        db = abs(F(F(F(ny*F(p2[1]+p3[1]))*F(.5))+F(F(nx*F(p2[0]+p3[0]))*F(.5))-d))
        top_max, bottom_max = max(top_max, dt), max(bottom_max, db)
        dt, db = F(dt-half_height), F(db-half_height)
        top_sum, bottom_sum = F(top_sum+dt), F(bottom_sum+db)
        top_sq = F(top_sq+F(dt*dt)); bottom_sq += float(F(db*db))
    first_x, first_y = projected[0]
    ts = [F(F(px-first_x)/ny) if abs(nx) < abs(ny) else F(F(py-first_y)/nx) for px, py in projected]
    lo, hi = projected[min(range(len(ts)), key=ts.__getitem__)], projected[max(range(len(ts)), key=ts.__getitem__)]
    width = F(math.hypot(float(F(hi[0]-lo[0])), float(F(hi[1]-lo[1]))))
    angle, padding, up, down = map(F, row['float_args'])
    shift = F(180 if angle-F(b[0][5]) > 0 else -180)
    if abs(F(angle-F(b[0][5]))) <= 90:
        shift = F(0)
    angle = F(angle-shift)
    c, s = trig(angle)
    half_width = F(width*F(.5))
    avtop, avbottom = F(top_sum/n), F(bottom_sum/n)
    if row['integer_args'][0]:
        pad = F(F(min(width, height)*padding)*F(.5))
        offset_h = F(half_height+F(height*up))
        offx = F(F(offset_h*s)-F(F(half_width+pad)*c))
        offy = F(F(offset_h*c)+F(F(half_width+pad)*s))
        width = F(width+F(min(width, height)*padding))
        output_height = F(F(F(up+F(1))+down)*height)
    elif row['integer_args'][1]:
        offx = F(F(s*F(half_height+avtop))-F(half_width*c))
        offy = F(F(half_width*s)+F(c*F(half_height+avtop)))
        output_height = height
    else:
        offx = F(F(top_max*s)-F(half_width*c)); offy = F(F(top_max*c)+F(half_width*s))
        output_height = F(top_max+bottom_max)
    x = int(F(F(F(lo[0]+hi[0])*F(.5))+offx))
    y = int(F(F(F(lo[1]+hi[1])*F(.5))-offy))
    return dict(box=[x, y, math.ceil(float(width)), math.ceil(float(output_height)), float(angle)],
                statistics=[float(height), float(F(height_sq/float(n)-float(F(height*height)))),
                            float(avtop), float(F(top_sq/n-F(avtop*avtop))),
                            float(avbottom), float(F(bottom_sq/float(n)-float(F(avbottom*avbottom)))), float(angle_variance)])


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('mode', choices=['ransac', 'rectangle'])
    ap.add_argument('traces', type=Path)
    ap.add_argument('--out', type=Path, required=True)
    args = ap.parse_args()
    rows = []
    for path in sorted(args.traces.glob('fit-*.json')):
        if path.name.startswith('fit-out-'):
            continue
        raw = json.loads(path.read_text()); native = json.loads(path.with_name(path.name.replace('fit-', 'fit-out-')).read_text())
        actual = ransac(raw) if args.mode == 'ransac' else rectangle(raw)
        if args.mode == 'ransac':
            membership = all(actual[k] == native[k] for k in ('inliers', 'outliers'))
            # Nine significant decimal digits identify a float32 exactly, but
            # comparing them as doubles invents an error for large values.
            errors = {k: float(np.max(np.abs(np.array(actual[k])-np.array(native[k], dtype=np.float32))))
                      for k in ('angle', 'intercept', 'line', 'average_height') if k in actual}
            matched = membership and max(errors.values(), default=0) < .003
        else:
            membership = actual['box'][:4] == native['items'][0]['box'][:4]
            errors = dict(angle=abs(actual['box'][4]-native['items'][0]['box'][4]),
                          statistics=float(np.max(np.abs(np.array(actual['statistics'])-np.array(native['statistics'], dtype=np.float32)))))
            matched = membership and max(errors.values()) < .003
        rows.append(dict(file=raw['tag'], index=raw['index'], members=len(raw['members']), matched=matched,
                         membership_or_integer_box_matches=membership, errors=errors,
                         actual=actual if not matched else None, native=native if not matched else None))
    report = dict(mode=args.mode, captures=len(rows), all_match=all(r['matched'] for r in rows),
                  mismatches=sum(not r['matched'] for r in rows),
                  membership_or_integer_box_mismatches=sum(not r['membership_or_integer_box_matches'] for r in rows),
                  max_errors={k: max(r['errors'].get(k, 0) for r in rows) for k in rows[0]['errors']} if rows else {}, cases=rows)
    args.out.parent.mkdir(parents=True, exist_ok=True); args.out.write_text(json.dumps(report, indent=2)+'\n')
    print(json.dumps({k: v for k, v in report.items() if k != 'cases'}, indent=2))


if __name__ == '__main__':
    main()
