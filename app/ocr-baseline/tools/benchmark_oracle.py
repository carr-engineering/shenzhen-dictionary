"""Compare recognizers on the same labelled ReCTS line crops, excluding detection.

This diagnostic separates missed/merged detections from character-reading errors.
GT boxes are used only to cut evaluation inputs, not for fitting or tuning weights.
"""
import argparse
import hashlib
import json
import time
from pathlib import Path

import cv2
import onnxruntime as ort
from rapidocr.ch_ppocr_rec import TextRecInput
from rapidocr.utils.process_img import get_rotate_crop_image

from benchmark_models import ROOT, MODELS, CLS, CANDIDATES, configuration, make_engine, decode_image
from score import area, poly, fold, edit, han


def aligned_pairs(reference, prediction):
    """Minimum-edit alignment; matches/substitutions precede deletion/insertion ties."""
    dp = [list(range(len(prediction) + 1))]
    for i, a in enumerate(reference, 1):
        row = [i]
        for j, b in enumerate(prediction, 1):
            row.append(min(dp[i-1][j] + 1, row[-1] + 1, dp[i-1][j-1] + (a != b)))
        dp.append(row)
    i, j = len(reference), len(prediction)
    pairs = []
    while i or j:
        if i and j and dp[i][j] == dp[i-1][j-1] + (reference[i-1] != prediction[j-1]):
            pairs.append((i-1, j-1)); i -= 1; j -= 1
        elif i and dp[i][j] == dp[i-1][j] + 1:
            pairs.append((i-1, None)); i -= 1
        else:
            pairs.append((None, j-1)); j -= 1
    return pairs[::-1]


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--candidate", choices=CANDIDATES, required=True)
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--limit", type=int, default=0)
    args = ap.parse_args()
    ort.disable_telemetry_events()
    cv2.setNumThreads(1)
    engine = make_engine(args.candidate, 4)
    names = (ROOT / "results/rects-0-before/sample.txt").read_text().splitlines()
    if args.limit:
        names = names[:args.limit]
    args.out.mkdir(parents=True, exist_ok=True)
    model_paths = [MODELS / name for name in (*CANDIDATES[args.candidate][:2], CLS)]
    manifest = {"candidate": args.candidate, "sample": names,
                "configuration": configuration(args.candidate, 4),
                "model_hashes": {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in model_paths},
                "source_hashes": {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in
                                  [Path(__file__), Path(__file__).with_name("benchmark_models.py")]}}
    (args.out / "run.json").write_text(json.dumps(manifest, indent=2) + "\n")
    for name in ("benchmark_models.py", "benchmark_oracle.py"):
        (args.out / name).write_bytes(Path(__file__).with_name(name).read_bytes())
    counts = dict(images=0, lines=0, exact_lines=0, gt_characters=0, edit_distance=0,
                  han_characters=0, han_top1=0, han_top5=0, han_edit_distance=0, ms=0.0)
    with (args.out / "lines.jsonl").open("w") as out:
        for n, name in enumerate(names):
            image, scale = decode_image(ROOT / "data/rects/img" / name)
            gt = json.loads((ROOT / "data/rects/gt" / (Path(name).stem + ".json")).read_text())
            wanted = [g for g in gt["lines"] if not g.get("ignore", 0) and area(poly(g["points"])) > 0]
            import numpy as np
            crops = [get_rotate_crop_image(image, np.array(g["points"], dtype=np.float32).reshape(4, 2) * scale)
                     for g in wanted]
            if not crops:
                counts["images"] += 1
                continue
            start = time.perf_counter()
            classified = engine._load_cls_model()(crops)
            result = engine._load_rec_model()(TextRecInput(img=classified.img_list, return_word_box=True))
            counts["ms"] += (time.perf_counter() - start) * 1000
            assert len(result.txts) == len(wanted)
            for target, text, info in zip(wanted, result.txts, result.word_results):
                a, b = fold(target["transcription"]), fold(text)
                counts["lines"] += 1
                counts["exact_lines"] += a == b
                counts["gt_characters"] += len(a)
                counts["edit_distance"] += edit(a, b)
                counts["han_characters"] += sum(han(c) for c in a)
                counts["han_edit_distance"] += edit("".join(c for c in a if han(c)), "".join(c for c in b if han(c)))
                emitted = [e for e in info.ctc_emissions for _ in fold(e["text"])]
                assert len(emitted) == len(b)
                for gi, pi in aligned_pairs(a, b):
                    if gi is None or pi is None or not han(a[gi]):
                        continue
                    counts["han_top1"] += a[gi] == b[pi]
                    counts["han_top5"] += any(a[gi] == fold(alt[0]) for alt in emitted[pi]["alts"][:5])
                out.write(json.dumps({"file": name, "gt": target["transcription"], "prediction": text}, ensure_ascii=False) + "\n")
            counts["images"] += 1
            if (n + 1) % 50 == 0:
                print(args.candidate, f"{n+1}/{len(names)}", flush=True)
    summary = {"candidate": args.candidate, "counts": counts,
               "exact_line_accuracy": counts["exact_lines"] / max(1, counts["lines"]),
               "cer": counts["edit_distance"] / max(1, counts["gt_characters"]),
               "han_cer": counts["han_edit_distance"] / max(1, counts["han_characters"]),
               "han_top1_aligned": counts["han_top1"] / max(1, counts["han_characters"]),
               "han_top5_aligned": counts["han_top5"] / max(1, counts["han_characters"])}
    (args.out / "scores.json").write_text(json.dumps(summary, indent=2) + "\n")
    print(json.dumps(summary), flush=True)


if __name__ == "__main__":
    main()
