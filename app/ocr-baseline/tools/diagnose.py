"""Explain line errors using score.py's geometry and matching rules.

Usage: python3 diagnose.py <gt dir> <results dir> <output prefix>
Splits/merges are geometric candidates, not semantic ground truth: an edge
requires intersection >= 50% of the smaller polygon and >= 10% of the larger.
ReCTS often labels separate words on one visual row, so inspect examples.
"""
import argparse
from collections import Counter
import json
from pathlib import Path

from score import area, engine_output, fold, inter, iou, poly, edit


def analyse(gt, result, engine):
    scale = result.get("scale", 1)
    ignored = [poly(x["points"], scale) for key in ("lines", "chars")
               for x in gt[key] if x.get("ignore", 0) and area(poly(x["points"], scale)) > 0]
    wanted = [(poly(x["points"], scale), x["transcription"])
              for x in gt["lines"] if not x.get("ignore", 0) and area(poly(x["points"], scale)) > 0]
    lines, _ = engine_output(result, engine)
    kept = [(p, text) for p, text in lines
            if not any(inter(p, ig) > .5 * area(p) for ig in ignored)]
    used_g, used_d, matched = set(), set(), []
    pairs = sorted(((iou(g[0], d[0]), gi, di) for gi, g in enumerate(wanted)
                    for di, d in enumerate(kept)), reverse=True)
    for overlap, gi, di in pairs:
        if overlap < .5:
            break
        if gi in used_g or di in used_d:
            continue
        used_g.add(gi)
        used_d.add(di)
        matched.append((gi, di))
    edges = []
    for gi, (g, _) in enumerate(wanted):
        for di, (d, _) in enumerate(kept):
            shared = inter(g, d)
            if shared >= .5 * min(area(g), area(d)) and shared >= .1 * max(area(g), area(d)):
                edges.append((gi, di))
    g_degree = Counter(gi for gi, _ in edges)
    d_degree = Counter(di for _, di in edges)
    counts = Counter(
        gt_lines=len(wanted), detected_lines=len(kept), matched_lines=len(matched),
        missed_lines=len(wanted) - len(used_g), unmatched_detections=len(kept) - len(used_d),
        junk_candidates=sum(d_degree[di] == 0 for di in range(len(kept))),
        split_candidates=sum(n > 1 for n in g_degree.values()),
        merge_candidates=sum(n > 1 for n in d_degree.values()),
        wrong_text_matched_lines=sum(fold(wanted[g][1]) != fold(kept[d][1]) for g, d in matched),
        matched_line_edit_distance=sum(edit(fold(wanted[g][1]), fold(kept[d][1])) for g, d in matched),
    )
    examples = {
        "missed": [wanted[g][1] for g in range(len(wanted)) if g not in used_g],
        "junk_candidates": [kept[d][1] for d in range(len(kept)) if d_degree[d] == 0],
        "splits": [{"gt": wanted[g][1], "detected": [kept[d][1] for gg, d in edges if gg == g]}
                   for g, n in g_degree.items() if n > 1],
        "merges": [{"detected": kept[d][1], "gt": [wanted[g][1] for g, dd in edges if dd == d]}
                   for d, n in d_degree.items() if n > 1],
        "wrong_text": [{"gt": wanted[g][1], "detected": kept[d][1]}
                       for g, d in matched if fold(wanted[g][1]) != fold(kept[d][1])],
    }
    return counts, examples, used_g


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("gt", type=Path)
    ap.add_argument("results", type=Path)
    ap.add_argument("output", type=Path)
    args = ap.parse_args()
    totals = {e: Counter() for e in ("mlkit", "ours")}
    rows = []
    for path in sorted(args.results.glob("*.json")):
        result = json.loads(path.read_text())
        gt = json.loads((args.gt / (Path(result["file"]).stem + ".json")).read_text())
        found = {}
        for engine in totals:
            counts, examples, found[engine] = analyse(gt, result, engine)
            totals[engine].update(counts)
            rows.append({"file": result["file"], "engine": engine, **counts, "examples": examples})
        totals["ours"]["mlkit_found_ours_missed"] += len(found["mlkit"] - found["ours"])
        totals["ours"]["ours_found_mlkit_missed"] += len(found["ours"] - found["mlkit"])
    args.output.with_suffix(".json").write_text(json.dumps({"totals": totals, "images": rows}, ensure_ascii=False, indent=2) + "\n")
    keys = list(rows[0].keys())[:-1] if rows else ["file", "engine"]
    with args.output.with_suffix(".tsv").open("w") as out:
        out.write("\t".join(keys) + "\n")
        for row in rows:
            out.write("\t".join(str(row[k]) for k in keys) + "\n")
    print(json.dumps(totals, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
