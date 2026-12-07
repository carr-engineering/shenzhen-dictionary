"""Scores ML Kit and the own recogniser against ReCTS-style ground truth.

  python3 score.py <gt dir> <result dir> [--iou 0.5] [--details out.tsv]

<gt dir> holds one `<image stem>.json` per image in the ICDAR 2019 ReCTS format:
  {"chars": [{"points": [x1,y1,...,x4,y4], "transcription": "x", "ignore": 0}], "lines": [...]}
<result dir> holds the `<image file>.json` files written by BaselineRun.

Per engine:
  line P / R / F   detected lines matched one-to-one to ground-truth lines at polygon IoU >= --iou;
                   detections lying mostly in "ignore" regions count neither way
  line text        1 - normalised edit distance over matched lines (unmatched ground truth scores 0)
  char found       ground-truth characters with a detected character centred inside them
  char top-1       ... whose text is the ground truth (NFKC-folded); top-K where alternatives exist
  char box IoU     mean IoU of the found characters' boxes
  junk chars       detected characters centred in no ground-truth character, line or ignore region
Only Han characters are scored at character level unless --all-chars is given.
Ground-truth polygons with zero area (including missing-box sentinels) are excluded.
"""
import argparse, json, unicodedata
from pathlib import Path


def poly(points, scale=1.0):
    return [(points[i] * scale, points[i + 1] * scale) for i in range(0, len(points) - 1, 2)]


def area(p):
    return abs(sum(p[i][0] * p[(i + 1) % len(p)][1] - p[(i + 1) % len(p)][0] * p[i][1] for i in range(len(p)))) / 2


def clockwise(p):
    s = sum(p[i][0] * p[(i + 1) % len(p)][1] - p[(i + 1) % len(p)][0] * p[i][1] for i in range(len(p)))
    return p if s >= 0 else p[::-1]


def clip(subject, clipper):
    """Sutherland-Hodgman: both polygons convex, consistently wound."""
    out = subject
    for i in range(len(clipper)):
        a, b = clipper[i], clipper[(i + 1) % len(clipper)]
        src, out = out, []
        if not src:
            break

        def side(p):
            return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0])

        for j in range(len(src)):
            p, q = src[j], src[(j + 1) % len(src)]
            sp, sq = side(p), side(q)
            if sp >= 0:
                out.append(p)
            if (sp >= 0) != (sq >= 0) and sp != sq:
                t = sp / (sp - sq)
                out.append((p[0] + t * (q[0] - p[0]), p[1] + t * (q[1] - p[1])))
    return out


def inter(p, q):
    if len(p) < 3 or len(q) < 3:
        return 0.0
    r = clip(clockwise(p), clockwise(q))
    return area(r) if len(r) >= 3 else 0.0


def iou(p, q):
    i = inter(p, q)
    u = area(p) + area(q) - i
    return i / u if u > 0 else 0.0


def inside(pt, p):
    if len(p) < 3 or area(p) <= 0:
        return False
    p = clockwise(p)
    return all((p[(i + 1) % len(p)][0] - p[i][0]) * (pt[1] - p[i][1]) - (p[(i + 1) % len(p)][1] - p[i][1]) * (pt[0] - p[i][0]) >= 0 for i in range(len(p)))


def centre(p):
    return (sum(x for x, _ in p) / len(p), sum(y for _, y in p) / len(p))


def fold(s):
    return unicodedata.normalize("NFKC", s).replace(" ", "")


def han(c):
    return len(c) == 1 and (0x3400 <= ord(c) <= 0x9FFF or 0x20000 <= ord(c) <= 0x3347F)


def edit(a, b):
    row = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        prev, row[0] = row[0], i
        for j, y in enumerate(b, 1):
            prev, row[j] = row[j], min(row[j] + 1, row[j - 1] + 1, prev + (x != y))
    return row[-1]


def engine_output(result, engine):
    """-> (lines [(poly, text)], chars [(poly, text, [alternatives])])"""
    lines, chars = [], []
    if engine == "mlkit":
        for block in result["mlkit"]["blocks"]:
            for line in block["lines"]:
                lines.append((poly(line["box"]), line["text"]))
                for element in line["elements"]:
                    for s in element["symbols"]:
                        chars.append((poly(s["box"]), s["text"], [s["text"]]))
    else:
        for line in result["ours"]["lines"]:
            lines.append((poly(line["box"]), line["text"]))
            for c in line["chars"]:
                if c["text"].strip():
                    chars.append((poly(c["box"]), c["text"], [a[0] for a in c["alts"]]))
    return [l for l in lines if len(l[0]) >= 3], [c for c in chars if len(c[0]) >= 3]


class Tally:
    def __init__(self):
        self.gt_lines = self.det_lines = self.hit_lines = 0
        self.text = 0.0
        self.gt_chars = self.found = self.top1 = self.topk = self.det_chars = self.junk = 0
        self.box = 0.0
        self.ms = 0.0
        self.images = 0


def score(gt, result, engine, t, args, details):
    s = result.get("scale", 1.0)
    gt_lines = [(poly(l["points"], s), l["transcription"], bool(l.get("ignore", 0))) for l in gt.get("lines", [])]
    gt_chars = [(poly(c["points"], s), c["transcription"], bool(c.get("ignore", 0))) for c in gt.get("chars", [])]
    # ReCTS includes missing-box sentinels [-1, -1, ...]. They cannot be matched
    # spatially, and a degenerate polygon must not make every detection non-junk.
    gt_lines = [g for g in gt_lines if area(g[0]) > 0]
    gt_chars = [g for g in gt_chars if area(g[0]) > 0]
    ignore = [p for p, _, ig in gt_lines + gt_chars if ig]
    lines, chars = engine_output(result, engine)
    t.images += 1
    t.ms += result[engine]["ms"]

    wanted = [(p, text) for p, text, ig in gt_lines if not ig]
    kept = [l for l in lines if not any(inter(l[0], ig) > .5 * area(l[0]) for ig in ignore)]
    pairs = sorted(((iou(g[0], d[0]), gi, di) for gi, g in enumerate(wanted) for di, d in enumerate(kept)), reverse=True)
    used_g, used_d = set(), set()
    for v, gi, di in pairs:
        if v < args.iou:
            break
        if gi in used_g or di in used_d:
            continue
        used_g.add(gi); used_d.add(di)
        a, b = fold(wanted[gi][1]), fold(kept[di][1])
        t.text += 1 - edit(a, b) / max(1, len(a), len(b))
    t.gt_lines += len(wanted); t.det_lines += len(kept); t.hit_lines += len(used_g)

    scored = [(p, fold(text)) for p, text, ig in gt_chars if not ig and (args.all_chars or han(fold(text)))]
    centres = [centre(c[0]) for c in chars]
    taken = set()
    found = top1 = topk = 0
    for p, text in scored:
        best = None
        for ci, c in enumerate(chars):
            if ci not in taken and inside(centres[ci], p):
                v = iou(p, c[0])
                if best is None or v > best[0]:
                    best = (v, ci)
        if best is None:
            continue
        taken.add(best[1])
        c = chars[best[1]]
        found += 1
        t.box += best[0]
        top1 += fold(c[1]) == text
        topk += any(fold(a) == text for a in c[2][:args.topk])
    t.gt_chars += len(scored); t.found += found; t.top1 += top1; t.topk += topk
    regions = [p for p, _, _ in gt_lines + gt_chars]
    t.det_chars += len(chars)
    t.junk += sum(1 for ci in range(len(chars)) if not any(inside(centres[ci], p) for p in regions))
    if details:
        details.write(f"{result['file']}\t{engine}\t{len(used_g)}/{len(wanted)}\t{len(kept)}\t{top1}/{len(scored)}\t{topk}\n")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("gt"); ap.add_argument("results")
    ap.add_argument("--iou", type=float, default=.5)
    ap.add_argument("--topk", type=int, default=5)
    ap.add_argument("--all-chars", action="store_true")
    ap.add_argument("--details")
    args = ap.parse_args()
    details = open(args.details, "w", encoding="utf-8") if args.details else None
    tallies = {"mlkit": Tally(), "ours": Tally()}
    for path in sorted(Path(args.results).glob("*.json")):
        result = json.loads(path.read_text(encoding="utf-8"))
        gt_path = Path(args.gt) / (Path(result["file"]).stem + ".json")
        if not gt_path.exists():
            continue
        gt = json.loads(gt_path.read_text(encoding="utf-8"))
        for engine, t in tallies.items():
            if engine in result:
                score(gt, result, engine, t, args, details)
    print("engine\timages\tline P\tline R\tline F\tline text\tchar found\tchar top-1\tchar top-%d\tbox IoU\tjunk chars\tms/image" % args.topk)
    for engine, t in tallies.items():
        if not t.images:
            continue
        p = t.hit_lines / max(1, t.det_lines); r = t.hit_lines / max(1, t.gt_lines)
        print("%s\t%d\t%.1f\t%.1f\t%.1f\t%.1f\t%.1f\t%.1f\t%.1f\t%.2f\t%.1f%%\t%.0f" % (
            engine, t.images, 100 * p, 100 * r, 200 * p * r / max(1e-9, p + r), 100 * t.text / max(1, t.gt_lines),
            100 * t.found / max(1, t.gt_chars), 100 * t.top1 / max(1, t.gt_chars), 100 * t.topk / max(1, t.gt_chars),
            t.box / max(1, t.found), 100 * t.junk / max(1, t.det_chars), t.ms / t.images))


if __name__ == "__main__":
    main()
