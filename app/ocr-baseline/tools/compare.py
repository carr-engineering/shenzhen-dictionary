"""Compare two result folders without assuming either output is ground truth.

Usage: python3 compare.py <before results> <after results>
Lines are paired greedily at polygon IoU >= 0.5. This measures output changes,
not accuracy; in particular, an increased line count can be text or junk.
"""
import argparse
import json
from pathlib import Path

from score import engine_output, fold, iou


def load_results(directory):
    results = {}
    for path in directory.glob("*.json"):
        result = json.loads(path.read_text())
        if "file" in result:
            if result["file"] in results:
                raise ValueError(f"Duplicate image in {directory}: {result['file']}")
            results[result["file"]] = result
    if not results:
        raise ValueError(f"No image results in {directory}")
    return results


def compare(before, after, engine):
    old, old_chars = engine_output(before, engine)
    new, new_chars = engine_output(after, engine)
    pairs = sorted(((iou(a[0], b[0]), i, j) for i, a in enumerate(old)
                    for j, b in enumerate(new)), reverse=True)
    used_old, used_new = set(), set()
    same_text = 0
    for overlap, i, j in pairs:
        if overlap < .5:
            break
        if i in used_old or j in used_new:
            continue
        used_old.add(i)
        used_new.add(j)
        same_text += fold(old[i][1]) == fold(new[j][1])
    return [len(old), len(new), len(used_old), same_text,
            len(old_chars), len(new_chars), before[engine]["ms"], after[engine]["ms"]]


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("before", type=Path)
    ap.add_argument("after", type=Path)
    args = ap.parse_args()
    before = load_results(args.before)
    after = load_results(args.after)
    if before.keys() != after.keys():
        ap.error("Result folders must contain exactly the same image filenames")
    print("file\tengine\tlines before\tlines after\tpaired lines\tsame text\tchars before\tchars after\tms before\tms after")
    for name in sorted(before):
        for engine in ("mlkit", "ours"):
            print("\t".join(map(str, [name, engine, *compare(before[name], after[name], engine)])))


if __name__ == "__main__":
    main()
