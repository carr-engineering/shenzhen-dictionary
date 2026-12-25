"""Offline drawing audit. Keep the frozen release immutable and emit replayable edits."""

import argparse
import collections
import csv
import gzip
import itertools
import json
import math
import sys
from pathlib import Path

import cv2
import numpy as np
from consensus import FontCheck
from quality import classes, ink, polygon, severity, weak_joins, weights
from references import FILES, HERE, build, verify
from reflow import resize

refit = build.refit

sys.path.insert(0, str(build.ANIMATOR / "strokes/tools"))
import generate_stroke_data as codec

# Reviewed grouping templates, in target playback order. A dot reuses the
# original target. Even when fitting a whole unit, keep the target's tap regions.
LAYOUTS = {
    "䬟": ".1-9@31,952,109,939 .10-24@560,974,68,745",
    "䬅": ".1-9@31,947,109,939 .10-15@563,977,74,733",
    "㔸": ".1 .2-11@268,806,205,789 .12",
    "㼓": "瓤18-22@45,408,141,906 .6-15@416,978,58,942",
    "䬕": "飄12-20@42,482,117,911 飄12-20@515,982,115,943",
    "䴑": ".1-22@37,515,63,946 鷗12-22@527,980,67,945",
    "翽": ".1-13@41,538,60,939 翔7-12@548,977,152,869",
    "嬹": ".1-3@41,323,143,932 .4-19@332,973,76,938",
    "䫜": ".1-9@57,464,165,859 .10-18@474,949,72,954",
    "䌱": ".1-6@37,278,112,905 .7-12@306,968,53,428 .13-16@294,476,441,953 .17-21@486,755,490,912 .22-24@764,988,465,920",
    "臝": ".1-6@146,875,54,443 .7-10@57,267,457,945 .11-18@282,703,458,962 .19-21@725,976,481,916",
    "𬱳": ".1-17@42,562,58,952 .18-23@574,981,120,882",
    "𲋃": ".1-13@41,532,84,925 .14-19@542,961,103,930",
    "葈": ".1-3@110,906,55,256 .4-8@208,798,273,562 .9-12@54,964,574,957",
    "盭": ".1-3@140,514,57,286 .4-11@63,533,297,661 .12-15@544,975,118,641 .16-20@73,958,679,951",
    "𰿇": ".1-5@29,278,115,887 .6-19@283,752,66,963 .20-21@773,965,91,926",
    "䘁": ".1-14@56,964,51,556 .15-20@206,839,565,959",
    "䰟": ".1-4@148,873,55,277 .5-13@82,950,288,952",
    "㠖": ".1-3@247,783,44,282 .4-16@89,947,292,973",
    "㒅": ".1-2 .3-4@327,973,60,202 .5-10@421,878,212,581 .11-14@325,973,591,945",
    "袲": ".1-2@95,936,44,195 .3-8@185,838,208,614 .9-12@61,969,630,958",
    "邉": ".1-6@407,805,52,342 .7-11@321,933,352,558 .12-14@433,787,565,766 .15-17",
    "擨": ".1-3@44,305,96,946 .4-13@319,675,54,936 .14-17@683,991,120,916",
    "䉚": ".1-6@86,948,43,236 .7-11@212,799,243,446 .12-13@87,941,460,605 .14-17@237,873,566,964",
    "䌎": ".1-11@58,962,42,507 .12-17@209,831,520,961",
    "㚃": ".1-3@198,815,54,279 .4-5@64,955,290,445 .6-9@241,793,398,693 .10-12@122,902,704,941",
    "䙝": ".1-2@109,899,50,195 .3-13@123,910,210,623 .14-17@78,969,640,969",
    "䠢": ".1-3@78,958,41,206 .4-8@215,831,210,401 .9-10@69,960,413,558 .11-17@142,921,532,973",
    "薓": ".1-3@100,934,61,237 .4-6@60,312,271,942 .7-14@332,948,246,658 .15-16@344,926,672,971",
    "瀒": ".1-3 .4-11@338,976,48,459 一@360,963,476,551 .13-18@436,898,578,951",
    "𤩡": ".1-4@46,302,144,859 .5-6@314,936,51,266 .7-8@310,979,273,975 一@422,842,382,449 .10-16@403,871,460,855",
    "䆯": ".1-5@132,891,54,282 .6-13@83,935,285,608 .14-16@132,894,612,962",
    "䢽": ".1-6@65,963,45,464 .7-13@245,841,471,971",
    "㳤": "洲1-3@48,291,120,930 淑1@304,431,216,380 升2@282,973,366,493 升3@304,527,89,936 升4@690,778,56,964 洲4@330,421,549,723 洲6@551,651,550,735 洲8@806,935,528,714",
    "㳷": "洲1-3@41,286,119,929 忽1-4@306,966,60,517 普9-12@382,883,527,955",
    "䏿": "啓1-8@48,980,55,524 胄6-9@272,763,531,960",
    "䘕": "街1-3@35,307,77,956 亢@292,664,129,848 街10-12@685,979,108,949",
    "䘙": "衛1-3@36,280,85,953 韋2,1,3-9@253,696,39,590 師7-10@262,694,596,977 衛13-15@692,990,93,943",
    "䢥": "正@328,930,56,346 道5-9@437,818,359,776 道10-12@53,974,161,954",
    "䥥": "鐮1-8@42,357,105,886 鐮9-10@418,956,57,199 鐮12-13@521,853,170,370 鐮14@418,984,304,407 鐮11@324,503,346,929 鐮15-21@404,986,342,970",
    "䭬": "旨@62,431,126,886 巢1-3@488,936,57,311 首3-9@446,975,332,967",
    "䯧": "亭1-7@68,961,49,573 高6-10@158,877,517,974",
}


def slots(recipe, row):
    pieces = []
    i = 0
    for word in recipe.split():
        spec, _, bounds = word.partition("@")
        ch = spec[0] if spec[0] != "." else ""
        n = len(build.indices(spec[1:], len((BASE[ch] if ch else row)["strokes"])))
        pieces.append([ch, spec[1:], bounds, list(range(i, i + n))])
        i += n
    if i != len(row["strokes"]):
        raise ValueError(recipe)
    return pieces


def layout(ch, row, proof):
    if ch in LAYOUTS:
        return LAYOUTS[ch]
    parts = proof.get("parts", [])
    names = [p[0] for p in parts]
    n = len(row["strokes"])
    if len(parts) == 2 and names[1] == "敝" and ch in "䠥䥕獙𬭯":
        return f".1-{n - 11}@36,335,92,898 .{n - 10}-{n}@342,990,68,958"
    if names and len(parts) == 2 and (ch in "麘䴩麛䦳䦠闥䦥龤䶳龢䟑"):
        if not all(
            j == 0 or proof["order"][i - 1] == [k, j - 1]
            for i, (k, j) in enumerate(proof["order"])
        ):
            return
        if names[0] == "鹿":
            return f".1-11@64,933,40,772 .12-{n}@263,931,559,971"
        if names[0] == "門":
            return f".1-8@65,956,61,965 .9-{n}@252,766,392,835"
        if names[0] == "龠":
            return f".1-17@35,550,64,954 .18-{n}@563,981,114,906"
        if names[0] == "走":
            return ".1-7@48,980,83,961 .8-24@498,948,48,740"
    if (
        [p[0] for p in parts[:3]] == ["士", "冖", "一"]
        and len(parts) == 5
        and parts[-1][0] == "殳"
        and proof["code"].startswith("121451")
        and proof["code"].endswith("3554")
        and proof["order"]
        == [[i, j] for i, p in enumerate(parts) for j in range(len(p[2]))]
    ):
        return f"穀1-6@56,502,50,467 .7-{len(row['strokes']) - 4}@88,464,480,932 穀12-15@505,987,112,927"


def pressure(row, amount=1):
    result = row["strokes"][:]
    edits = []
    for i, ratio in enumerate(weights(row)):
        if 0.81 < ratio < 1.24:
            continue
        gain = round(
            1 + amount * (min(2.15, max(0.51, max(0.01, ratio) ** -0.79)) - 1), 4
        )
        result[i] = refit.adjust(result[i], row["medians"][i], gain, codec)
        edits.append([i, gain])
    return dict(row, strokes=result), edits


def load():
    global BASE
    BASE = build.load_corpus(codec)
    with gzip.open(HERE / "released.json.gz") as stream:
        source = json.load(stream)
    data = build.component_data.apply_expansion(source["records"])
    build.apply_reviews(codec, BASE, data, refined=False)
    return data, source["evidence"]


def bounds(row, ids):
    corners = [cv2.boundingRect(p) for i in ids for p in polygon(row["strokes"][i])]
    return [
        4 * min(x for x, y, w, h in corners),
        4 * max(x + w - 1 for x, y, w, h in corners),
        4 * min(y for x, y, w, h in corners),
        4 * max(y + h - 1 for x, y, w, h in corners),
    ]


def groups(row):
    for i, name in enumerate(row["components"]):
        ids = [j for j, v in enumerate(row["strokeComponents"]) if v == i]
        if len(ids) >= 2:
            yield name, ids


def library(base, refs):
    # Match an occurrence as a whole. A label alone is insufficient evidence:
    # require the corresponding order in both source and destination.
    from quality import best_code

    index = collections.defaultdict(list)
    for c, r in sorted(base.items()):
        code, _ = best_code(r["medians"], refs.get(c, ()))
        if not code:
            continue
        for name, ids in [(c, list(range(len(code)))), *groups(r)]:
            key = name, "".join(code[j] for j in ids)
            index[key].append((c, ids))
    return index


def substitutions(row, code, index):
    from references import benchmark

    for name, ids in groups(row):
        key = name, "".join(code[j] for j in ids)
        if key not in index:
            continue
        box = bounds(row, ids)
        w, h = box[1] - box[0], box[3] - box[2]
        target = np.stack([benchmark.sample(row["medians"][j]) for j in ids])
        matches = []
        for donor, src in index[key]:
            l, r, t, b = bounds(BASE[donor], src)
            sx, sy = w / max(1, r - l), h / max(1, b - t)
            if min(sx, sy) < 0.64 or max(sx, sy) > 1.42 or not 0.72 < sx / sy < 1.38:
                continue
            matches.append((abs(math.log(sx)) + abs(math.log(sy)), donor, src))
        best, choice = 60, None
        for cost, donor, src in sorted(matches)[:14]:
            selection = ",".join(str(i + 1) for i in src)
            piece = [donor, selection, ",".join(map(str, box)), ids]
            test = refit.place(codec, build.transform, BASE, row, [piece])
            actual = np.stack([benchmark.sample(test["medians"][j]) for j in ids])
            offsets = np.linalg.norm(actual - target, axis=-1)
            error = offsets.mean() + 0.24 * offsets.max() + 22 * cost
            if error < best and offsets.max() < 100:
                best, choice = error, piece
        if choice:
            yield choice


def masks(row):
    return [
        cv2.fillPoly(np.zeros((256, 256), np.uint8), polygon(p), 1)
        for p in row["strokes"]
    ]


def topology(images):
    # Ignore tiny antialiasing artifacts, preserve legible counters and pen contacts.
    region = np.bitwise_or.reduce(images)
    _, _, stats, _ = cv2.connectedComponentsWithStats(1 - region, connectivity=4)
    return sum(area >= 20 for area in stats[1:, 4])


def safe(before, after, pieces):
    if set(ink(after)) - set(ink(before)) or weak_joins(after):
        return False
    left, right = masks(before), masks(after)
    if topology(left) != topology(right):
        return False
    moved = {j: k for k, (_, _, _, ids) in enumerate(pieces) for j in ids}
    changed = [p != q for p, q in zip(before["strokes"], after["strokes"])]
    for i, j in itertools.combinations(range(len(left)), 2):
        if not changed[i] and not changed[j]:
            continue
        old = cv2.countNonZero(cv2.bitwise_and(left[i], left[j]))
        new = cv2.countNonZero(cv2.bitwise_and(right[i], right[j]))
        if old >= 6 and new < min(5, old) or old == 0 and new > 3:
            return False
        if (
            (i in moved or j in moved)
            and moved.get(i) != moved.get(j)
            and new > old + 4
        ):
            return False
    return True


def candidate(ch, row, proof, index, font):
    orig = list(weights(row))
    extreme = severity(orig)
    method = proof["method"]
    recipe = layout(ch, row, proof)
    blocks = []
    if recipe:
        blocks = slots(recipe, row)
    elif method == "trajectory":
        blocks = list(substitutions(row, proof["code"], index))
    # Two-sided outliers or a persistent weight mismatch between components.
    uneven = (
        extreme >= 1.42
        or (max(orig) > 1.22 and min(orig) < 0.74)
        or sum(t < 0.74 or t > 1.30 for t in orig) >= 3
    )
    if not blocks and not uneven:
        return
    if ch in build.ORIGINAL_EDITS or method not in ("compose", "variant", "trajectory"):
        return
    for pieces in [blocks, []] if blocks and uneven and not recipe else [blocks]:
        placed = refit.place(codec, build.transform, BASE, row, pieces)
        for amount in (1, 0.67, 0.4):
            trial, edits = pressure(placed, amount)
            if not edits and not pieces:
                break
            if recipe:
                # The diagonal in 亷 runs into 兼. Only the two already
                # intersecting stroke pairs may meet across those labels.
                if ch == "䥥":
                    images = masks(trial)
                    overlaps = {
                        (i + 1, j + 1)
                        for i, j in itertools.combinations(range(len(images)), 2)
                        if row["strokeComponents"][i] != row["strokeComponents"][j]
                        and cv2.countNonZero(images[i] & images[j]) > 4
                    }
                    if overlaps - {(13, 14), (14, 16)} or (13, 14) not in overlaps:
                        continue
                    checked = dict(trial, strokeComponents=[0] * 8 + [1] * 13)
                else:
                    checked = trial
                if ink(checked) or weak_joins(trial):
                    continue
            elif not safe(row, trial, pieces):
                continue
            after = severity(weights(trial))
            if not recipe and (
                after > max(1.35, extreme) or (not pieces and after >= extreme)
            ):
                continue
            ref = font.match(ch, row)
            current = font.match(ch, trial) if ref else None
            if (
                not recipe
                and ref
                and (current[0] > ref[0] + 0.42 or current[1] > ref[1] + 1.6)
            ):
                continue
            return {
                "before": refit.digest(row),
                "after": refit.digest(trial),
                "pieces": pieces,
                "pressure": edits,
                "kind": "layout" if recipe else "unit" if pieces else "weight",
                "severity": [extreme, after],
                "reference": [ref, current],
            }


def main():
    from references import benchmark

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sources", type=Path, default=build.ROOT / "work/coverage")
    parser.add_argument(
        "--out", type=Path, default=build.ROOT / "pipeline/out/drawing-quality"
    )
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    data, evidence = load()
    for key in ("BabelStoneHan.ttf", "stroke.dict.yaml"):
        verify(args.sources / key, FILES[key])
    font = FontCheck(args.sources / "BabelStoneHan.ttf")
    refs = benchmark.read_rime(args.sources / "stroke.dict.yaml")
    index = library(BASE, refs)
    brushes = brush_library(refs)
    plans = {}

    stats = []
    for j, (c, row) in enumerate(sorted(data.items())):
        if j % 1000 == 0:
            print(j, len(plans), flush=True)
        initial = candidate(c, row, evidence[c], index, font)
        plan = improve(c, row, evidence[c], index, font, initial)
        plan = trace_finish(c, row, evidence[c], font, brushes, plan)
        before = severity(weights(row))
        if plan:
            plans[c] = plan
            refit.replay(codec, build.transform, BASE, row, plan)
        stats.append(
            (
                c,
                evidence[c]["method"],
                before,
                plan["severity"][1] if plan else before,
                plan["kind"] if plan else "unchanged",
            )
        )
    save(args.out, plans, stats)


def save(outdir, plans, stats):
    with (outdir / "refits.json").open("w") as out:
        out.write(
            "{\n"
            + ",\n".join(
                json.dumps(k, ensure_ascii=False)
                + ":"
                + json.dumps(v, ensure_ascii=False, separators=(",", ":"))
                for k, v in plans.items()
            )
            + "\n}\n"
        )
    with (outdir / "scan.tsv").open("w") as out:
        csv.writer(out, delimiter="\t").writerows(stats)
    print(collections.Counter(x[-1] for x in stats))
    print("skipped templates", set(LAYOUTS) - plans.keys())


def improve(ch, row, proof, index, font, plan):
    if ch in build.ORIGINAL_EDITS or proof["method"] not in (
        "compose",
        "variant",
        "trajectory",
    ):
        return plan
    if layout(ch, row, proof):
        return plan
    before = severity(weights(row))
    best = plan["severity"][1] if plan else before
    traces = proof["method"] == "trajectory"
    if traces and plan and plan["pieces"]:
        return plan
    if not traces and before < 1.71:
        return plan
    ref = font.match(ch, row)
    if not ref:
        return plan
    if traces:
        # A poor fit in one piece must not block a different independent piece.
        options = [[b] for b in substitutions(row, proof["code"], index)]
    else:
        options = [resize(row, proof)]
    for pieces in options:
        if not pieces:
            continue
        placed = refit.place(codec, build.transform, BASE, row, pieces)
        for amount in (1, 0.64):
            trial, edits = pressure(placed, amount)
            after = severity(weights(trial))
            if after > max(1.38, best + 0.07) or not safe(row, trial, pieces):
                continue
            test = font.match(ch, trial)
            if test[0] > ref[0] + 0.26 or test[1] > ref[1] + 1.25:
                continue
            if not traces and after >= best and test[0] > ref[0] - 0.18:
                continue
            return {
                "before": refit.digest(row),
                "after": refit.digest(trial),
                "pieces": pieces,
                "pressure": edits,
                "kind": "unit" if traces else "spacing",
                "severity": [before, after],
                "reference": [ref, test],
            }
    if best < 1.42:
        return plan
    # A single dense counter can veto a global gain. Try the worst strokes
    # separately and keep the largest safe correction for each.
    trial = dict(row, strokes=row["strokes"][:])
    edits = []
    for i, ratio in enumerate(weights(row)):
        if 0.77 < ratio < 1.28:
            continue
        for amount in (1, 0.60, 0.30):
            gain = round(1 + amount * (max(0.52, min(2.0, ratio**-0.8)) - 1), 4)
            paths = trial["strokes"][:]
            paths[i] = refit.adjust(paths[i], row["medians"][i], gain, codec)
            test = dict(row, strokes=paths)
            if safe(row, test, []):
                edits.append([i, gain])
                trial = test
                break
    after = severity(weights(trial))
    if after >= best:
        return plan
    test = font.match(ch, trial)
    if test[0] > ref[0] + 0.42 or test[1] > ref[1] + 1.6:
        return plan
    return {
        "before": refit.digest(row),
        "after": refit.digest(trial),
        "pieces": [],
        "pressure": edits,
        "kind": "weight",
        "severity": [before, after],
        "reference": [ref, test],
    }


def brush_library(refs):
    from types import SimpleNamespace

    from nibs import Brushes

    return Brushes(SimpleNamespace(base=BASE, refs=refs))


def trace_finish(ch, row, proof, font, brushes, plan):
    if proof["method"] != "trajectory" or ch in build.ORIGINAL_EDITS or plan:
        return plan
    from references import benchmark

    # For a trace that has no complete matching component, try original pen
    # strokes only in synthetic slots. Keep turns, directions and all neighbours.
    keys = brushes.recipe(ch, row, proof["code"])
    present = proof["trajectory"].get("brushes", [None] * len(keys))
    pieces = []
    trial = row
    for i, key in enumerate(keys):
        if not key or present[i]:
            continue
        donor, j = key
        box = ",".join(map(str, bounds(row, [i])))
        piece = [donor, str(j + 1), box, [i]]
        placed = refit.place(codec, build.transform, BASE, trial, [piece])
        actual = benchmark.sample(placed["medians"][i])
        target = benchmark.sample(row["medians"][i])
        if (
            np.linalg.norm(actual - target, axis=-1).max() > 32
            or proof["code"][i] not in classes(placed["medians"][i])
            or not 0.79 < list(weights(placed))[i] < 1.21
        ):
            continue
        if safe(trial, placed, [piece]):
            pieces.append(piece)
            trial = placed
    if not pieces or not safe(row, trial, pieces):
        return plan
    ref = font.match(ch, row)
    if not ref:
        return plan
    current = font.match(ch, trial)
    if current[0] > ref[0] + 0.22 or current[1] > ref[1] + 1:
        return plan
    return {
        "before": refit.digest(row),
        "after": refit.digest(trial),
        "pieces": pieces,
        "pressure": [],
        "kind": "brush",
        "severity": [severity(weights(row)), severity(weights(trial))],
        "reference": [ref, current],
    }


if __name__ == "__main__":
    main()
